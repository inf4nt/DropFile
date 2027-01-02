# Spec: TUI architecture

Status: in progress (2026-12-31, revised 2027-01-01). Implemented through stage: 11 of 12.

Modules, classes, threads, errors and decisions of `dropft`, the terminal interface of DropFile. Screens and keys are in [components.md](components.md), the behavior of every command in [commands.md](commands.md), builds and launchers in [build-and-launch.md](build-and-launch.md), the order of work in [implementation-plan.md](implementation-plan.md).

How to read the names. A number in the "Stage" column is the stage of `implementation-plan.md` that creates the thing; before that stage it does not exist. Line numbers belong to commit `12abe471`. Path prefixes: `cli/` is `dropfile-cli/src/main/java/com/evolution/dropfilecli/`, `daemon/` is `dropfile-daemon/src/main/java/com/evolution/dropfiledaemon/`, `common/` is `dropfile-common/src/main/java/com/evolution/dropfile/common/`, `store/` is `dropfile-store/src/main/java/com/evolution/dropfile/store/`.

## 1. Context

DropFile has a daemon and a command line client. The client is a Spring Boot application that starts, sends one request to `/api/*`, prints the answer and exits. The TUI is a second client of the same API: it stays open, refreshes by itself and lets the user pick rows instead of typing ids.

Facts about the current code that the design rests on:

| Fact | Evidence | Consequence |
|---|---|---|
| The API client reads the daemon token from the store for every request. | `dropfile-client/src/main/java/com/evolution/dropfile/client/DaemonClient.java:287`, `:292-297` | A restarted daemon writes a new token and the next request picks it up. The TUI must not keep the token. |
| A wrong or missing token, a caller that is not on loopback and an unknown path get a 404 with an empty body. So does every request before the startup phases are over. | `daemon/security/GlobalOncePerRequestFilter.java:44-59`, `daemon/bootstrap/EndpointReadinessGuardAspect.java:46-51` | A 404 does not say whether the daemon is starting or belongs to another installation. The TUI says both. |
| A failed operation is a 400 with a text, and the text can be empty. | `daemon/controller/GlobalControllerExceptionHandler.java:43-53` | The TUI needs its own text for an empty answer. |
| Every valid `/api` request counts as activity, and the daemon stops after 30 minutes without activity. | `daemon/activity/ActivityTracker.java:75-92`, `dropfile-daemon/src/main/resources/application.properties:47` | A TUI that polls forever would keep the daemon alive forever, so polling pauses (A14). |
| `share add` answers after the file is hashed, and the file is in `share ls` only after that. | `daemon/facade/ApiConnectionsShareFacade.java:49-87` | The TUI shows files that are being added itself (`commands.md`, section 7). |
| `quickshare ls` walks every shared folder to compute its size, on every call. | `daemon/facade/ApiQuickShareFacade.java:136-152` | Links are refreshed every 5 seconds, not every second. |
| In the CLI only two classes use the types of `dropfile-store`: the client and the configuration. Only two other classes import the client. | `DaemonClient` and `DropFileCliConfiguration` (line numbers of the commit before stage 2); `cli/command/AbstractCommandHttpHandler.java:3`, `cli/command/daemon/DaemonStartCommand.java:3` | The client can move to a library almost without touching the commands. |

Given by the maintainer, not open for discussion here:

- a new module `dropfile-tui` with the command `dropft`; no dependency on `dropfile-cli`; the behavior of the CLI does not change;
- only `/api/*`, and a new endpoint only with a reason; network and file system never block the UI thread; no backward compatibility;
- `dropfile-tui` is a Spring Boot application, like `dropfile-cli`;
- the UI is built with the Toolkit DSL of TamboUI, called through its class name (`Toolkit.column(...)`), because static imports are for test libraries only;
- no start-up cache of the JVM for now (2.7);
- all texts of the program are English, other keyboard layouts are not supported, and actions are combinations with Ctrl (`components.md`, section 3);
- Termux works: the maintainer checked it with a large TamboUI prototype on a phone.

**No new endpoint is needed.** Every screen works with the endpoints that the CLI uses.

## 2. Decisions

Measurements below: JDK 25.0.5 on Windows 11, one CPU (`-XX:ActiveProcessorCount=1`), `-Xmx128m`, a throw-away prototype of this specification outside the repository, median of 5 runs on 2027-01-01. "First frame" is the time from the creation of the process until the title `dropft: menu` is on an 80x24 pseudo console.

### 2.1 Where the shared daemon client lives

| Option | For | Against |
|---|---|---|
| **New library `dropfile-client`** | One client for the CLI and the TUI. The fix of `BACKLOG.md` item 6 (the client must verify the daemon it talks to) is then made once. The TUI cannot reach CLI classes. No Spring. | One more module in the root `pom.xml`, four release Dockerfiles and `docker/Dockerfile`. |
| In `dropfile-common` or `dropfile-store` | No new module. | The daemon would get an HTTP client for its own API. `dropfile-common` cannot see the store, which the client needs for the token. |
| The TUI depends on `dropfile-cli` | Nothing moves. | Ruled out by the task. It would also bring picocli and all commands of the CLI. |
| A copy in the TUI | The CLI is not touched. | Two clients to keep equal, and `BACKLOG.md` item 6 has to be fixed twice. |

**Chosen: `dropfile-client`** (stage 2). It holds `DaemonClient` with the methods and messages it has now, the wiring of the token store, and the two things that only the TUI needs today but that are about the daemon and not about the UI: a check that says why the daemon cannot be used, and the start of the daemon.

### 2.2 Spring Boot in the TUI

| Option | For | Against |
|---|---|---|
| **Spring Boot 4.1, as in the CLI** | One style in all modules: the same `pom.xml`, `@Value` settings, configuration classes and launcher. No code of our own for reading settings. | First frame after 0.88 s; an earlier prototype in plain Java, built on the widgets, needed 0.36 s. The jar has 15.4 MB instead of 5.9 MB. On a phone it was not measured. |
| Plain Java, objects created in the main class | The fast start. | Ruled out by the maintainer. |

**Chosen: Spring Boot** (decision of the maintainer). What follows from it:

| Question | Decision | Reason |
|---|---|---|
| Spring AOT | The Maven goal `process-aot` runs as in the CLI, and the launchers pass `-Dspring.aot.enabled=true`, so the generated bean definitions are also used. The program starts without this property too. | First frame after 0.88 s instead of 1.00 s. |
| Which classes know Spring | Only the main class and the packages `config` and `terminal`. Everything else is ordinary Java that `DropFileTuiConfiguration` creates. | Screens and components are tested without a context (section 11), and a section is created anew each time it is opened. |
| Lazy initialization | No. | It gained nothing (0.87 s). |
| A faster start | The options in the table below are not used. | Open question 6 in [README.md](README.md). |

Seconds until the first frame, with the Panama backend. On the right the process was also bound to one core of the processor (median of 3 runs), so the compiler of the JVM takes its time from the program:

| Variant | One CPU for the JVM | Bound to one core |
|---|---|---|
| **chosen: Spring Boot jar, Spring AOT on** | 0.88 | 2.5 |
| the same, Spring AOT off | 1.00 | 2.9 |
| chosen, with `-XX:TieredStopAtLevel=1` | 0.76 | 1.2 |
| chosen, but the jar unpacked | 0.71 | 2.0 |
| both | 0.61 | 0.94 |
| plain Java, the earlier prototype | 0.36 | 0.88 |

Spring AOT is code that the Maven build generates. It has nothing to do with the AOT cache of the JVM, which is not used (2.7).

### 2.3 Which level of TamboUI

| Option | For | Against |
|---|---|---|
| **Toolkit DSL** | Focus, dialog boxes, forms with checks and masked fields, text fields, lists and scrolling text come from the library. | Some parts are missing and are built inside the Toolkit, see the table below. |
| `TuiRunner` and the widgets, with a component model of our own | Full control. | Ruled out by the maintainer: it repeats what the DSL has. |
| CSS styling | Themes. | Nothing in the requirements needs themes. |
| The terminal backend only | No dependency on an experimental UI layer. | The event loop, the resize handling and the diffing would be ours. |

**Chosen: the Toolkit DSL** (decision of the maintainer). Each row was checked with version 0.7.0, in its sources and with the prototype:

| Need | What the Toolkit gives | What `dropft` adds |
|---|---|---|
| focus, Tab and Shift+Tab | `id(...)`, `focusable()`, `FocusManager` | `ScreenStack` remembers the focus of every open screen: the Toolkit forgets it when the element is not drawn |
| text field | `Toolkit.textInput`: typing, cursor, deleting words | `PastedText`: the field keeps the line breaks and control characters of a paste |
| masked field | fields of a form (`FormState.maskedField`); `textInput` has no mask | nothing: secrets are typed only in forms |
| form with checks | `Toolkit.form`, `FormState`, `Validators`; checkboxes and choices | `FormDialog`: buttons, one line for the problem, the state "busy" |
| dialog | `Toolkit.dialog`: box, title, centered, clears what is behind it | `Dialog`: width, margin, title |
| modal dialog | not complete: keys that the dialog does not use still reach global handlers and other elements | the screen below is drawn without focusable elements and key handlers, and one global handler consumes every key (D1 in `components.md`) |
| button | nothing | `Button` |
| choosing from a list | `Toolkit.list`: selection, movement, scrolling, scroll bar | Enter (`ChoiceDialog`, `MenuScreen`) |
| table | `Toolkit.table`: header, columns, one highlighted row | `DataTable`: keys, cursor and marks by id, filter, order, hidden columns, and only the visible rows |
| long text | `Toolkit.richTextArea`: scrolling | `DetailsView`: labels and values |
| content that depends on its size | nothing | `Sized` |
| screens that lie on each other | `Toolkit.stack` draws layers | `Screen`, `ScreenStack`: what is open and who gets the keys |

None of this needs a static import. TamboUI calls itself experimental, so only the packages `terminal`, `component`, `app`, `file` and `screen` may use it (`text` only `CharWidth`), and the version is pinned.

### 2.4 How screens are organized

| Option | For | Against |
|---|---|---|
| **A stack: menu, section, details or dialog** | Esc always goes one step back. One table is on the screen, so it works at width 40. The menu shows the structure of the CLI. | Two sections are never visible together. |
| Tabs or several panes | More information at once on a large terminal. | At 40x12 there is room for one table only. Needs a focus between panes and an extra key for it. |
| A command line inside the TUI | Close to the CLI. | The user would type ids again, which the task rules out. |

**Chosen: the stack.** A section is one CLI group with an `ls`-like command, and its name is the CLI path (`connections share`).

### 2.5 State and background work

| Option | For | Against |
|---|---|---|
| **Every screen owns its state, only the UI thread changes it, background work returns through the event queue** | No locks. A test drives a screen by calling its methods. | Every result has to go through `BackgroundTasks`. |
| One store of immutable state with messages (Elm style) | Easy to replay. | More types and code for eleven independent sections. |
| Push from the daemon | No polling. | Needs a new endpoint; the CLI's `--live` polls every second and that is enough (`cli/command/LiveExecutionStrategy.java:67`). |

**Chosen: state in the screens and polling.** Loads never overlap: the period counts from the end of one load to the start of the next.

**Threads for background work.** Platform daemon threads from a cached pool, not virtual threads. The launcher gives the JVM one CPU, so there is one carrier thread, and a blocking file call on Windows holds it: a slow folder would then also stop the network calls.

### 2.6 Terminal backend

| Option | For | Against |
|---|---|---|
| **Panama first, JLine 3 if it fails** | Panama starts 0.1 s faster and calls the operating system directly. JLine works where the native calls of the first one do not. | Two backends in the jar. |
| JLine 3 only | Widely used. | Slower start. Without a terminal it silently draws a 0x0 screen. On Windows a paste arrives as single keys, so a line break in it acts as Enter. |
| Panama only | Smallest jar. | No way out where it fails. |

**Chosen: both, in this order.** The TamboUI setting `tamboui.backend` (system property) or `TAMBOUI_BACKEND` (environment) with the value `panama` or `jline3` overrides the order, for support cases (A3). Both backends were started from the Spring Boot jar, with and without Spring AOT. The manifest entry `Enable-Native-Access: ALL-UNNAMED` of that jar is enough for the native calls; the JVM prints no warning.

### 2.7 Packaging and start-up cache

One executable Spring Boot jar, started with `java -jar`, like the other modules: `build-and-launch.md`, sections 2 and 3.

A start-up cache of the JVM (a class data sharing archive or the AOT cache) is postponed by the maintainer. There is no archive, no training run and no variable for it. A later one has to avoid the fault of `BACKLOG.md` item 18, and item 20 compares the two kinds for the CLI.

### 2.8 Settings

| Option | For | Against |
|---|---|---|
| **An own file, `conf/dropfile-tui.application.properties`** | Same layout as the daemon and the CLI, whose files are separate too (`release/Dockerfile.release.portable:34-35`). | Host and port are written in three files. |
| The CLI's file | One file less. | It holds CLI keys. A change for the CLI would silently change the TUI. |

**Chosen: an own file**, read by Spring Boot as in the other modules: `application.properties` is in the jar, the launcher names the file in `conf/` with `-Dspring.config.location`, and that file replaces the one in the jar as a whole. `TuiApplicationProperties` gets every value through `@Value("${...}")` without a default. The keys that both clients share keep the names they have in the CLI (`dropfile-cli/src/main/resources/application.properties:5-8`), so the environment variables of the launchers and of `docker/docker-compose.yaml` work for both.

The installation folder is not a setting. The launchers pass it as the system property `dropfile.home`, and it is read as `#{systemProperties['dropfile.home']}`. With `${dropfile.home}` Spring would also take an environment variable `DROPFILE_HOME`, which a user may have set for something else (seen with the prototype).

### 2.9 Starting the daemon

The TUI runs `bin/dropfd` of its installation, like `cli/command/daemon/DaemonStartCommand.java:48-83`, but it does not trust a process that is alive (`BACKLOG.md` item 19): it asks the daemon until it answers.

- Windows: `bin\dropfd.cmd` with redirected output. Never inherit the console: with redirected streams Java starts the process without a console window, and the daemon survives Ctrl+C in the TUI and the closed terminal.
- Linux, macOS, Termux: a direct child gets the hang-up signal when the terminal closes and dies. It is started as `sh -c "trap '' HUP; exec \"$0\"" <path of dropfd>`, which ignores that signal; the daemon still stops on a normal termination signal.

Both were tried with a real daemon process: closing the terminal did not stop it.

## 3. Modules

```
dropfile-common  <-  dropfile-store  <-  dropfile-client  <-  dropfile-cli   (Spring Boot, picocli)
                                                          <-  dropfile-tui   (Spring Boot, TamboUI)
                 <-  dropfile-daemon (does not use dropfile-client)
```

| Module | Stage | Package | Depends on |
|---|---|---|---|
| `dropfile-tui` | 1 | `com.evolution.dropfiletui` | stage 1: `spring-boot-starter`, `dropfile-common`, TamboUI, Lombok (optional); from stage 3 also `dropfile-client` and Jackson; from stage 6 also zxing |
| `dropfile-client` | 2 | `com.evolution.dropfile.client` | `dropfile-common`, `dropfile-store`, `jackson-databind`, Lombok (optional) |

`dropfile-cli` depends on `dropfile-client` from stage 2.

## 4. Library `dropfile-client`

Package `com.evolution.dropfile.client`. No Spring types.

| Class | Stage | Purpose |
|---|---|---|
| `DaemonClient` | 2 | The HTTP calls. The class of the CLI with its 40 public methods, their paths, headers, timeouts and messages unchanged. The only differences: package, no `@Component`, `DaemonClientSettings` instead of the CLI properties. |
| `DaemonClientSettings` | 2 | Address and timeout. |
| `DaemonSecretStoreFactory` | 2 | The wiring of `.daemon.bin` and `.installation.json` that is now in `cli/config/DropFileCliConfiguration.java:63-134`. |
| `DaemonProbe`, `DaemonStatus`, `DaemonState` | 3 | Why the daemon can or cannot be used. |
| `DaemonStarter` | 3 | Starts `bin/dropfd`. |

```java
@RequiredArgsConstructor
public class DaemonClient {
    private final HttpClient httpClient;
    private final DaemonClientSettings settings;
    private final DaemonSecretStore daemonSecretStore;
    private final ObjectMapper objectMapper;
    // public methods as in the CLI, all return HttpResponse<byte[]> and throw IOException
}

public record DaemonClientSettings(String host, int port, long requestTimeoutMillis) { }

public class DaemonSecretStoreFactory {
    public static DaemonSecretStore create(Path secretsDirectory, Path seedDirectory, ObjectMapper objectMapper);
}

public enum DaemonState { RUNNING, NOT_RUNNING, REJECTED, TOKEN_UNREADABLE, NO_ANSWER }

/** @param detail the reason in words, empty for RUNNING and NOT_RUNNING */
public record DaemonStatus(DaemonState state, String detail) { }

public class DaemonProbe {
    public DaemonProbe(HttpClient httpClient, DaemonClientSettings settings, DaemonSecretStore secretStore, ObjectMapper objectMapper);
    /** Blocks for at most 3 seconds and never throws. */
    public DaemonStatus check();
}

public class DaemonStarter {
    public DaemonStarter(Path applicationHome, boolean windows);
    /** @throws FileNotFoundException if bin/dropfd (bin\dropfd.cmd) does not exist */
    public Process start() throws IOException;
}
```

`DaemonSecretStoreFactory.create` builds the same objects as the CLI configuration does now: One difference: the seed store does not cache. The TUI runs long enough for the daemon to create or restore the seed, and a cached "no seed" would stay until the program is restarted (found on the running application at stage 3).

- `DefaultDaemonSecretStore` over `FileKeyValueStore` for `.daemon.bin` in the secrets directory, with `CryptoFileOperations(fileSystemOperations, new CryptoTunnelChaCha20Poly1305(), seedStore)` and `JsonSerdeOperations<>(objectMapper, DaemonSecret.class)`;
- the seed store: `InstallationSeedBootstrapStoreCacheable` over `CacheableFileKeyValueStore` for `.installation.json` in the seed directory, with `JsonSerdeOperations<>(objectMapper, UUID.class)`;
- `fileSystemOperations` is `new FileSystemOperations(new FileHelper())`.

Reading creates no files: with an empty or missing `conf/` the store is empty and the folder stays as it was (tried on 2026-12-31).

`DaemonProbe.check()` works in this order:

| Step | Result |
|---|---|
| Reading the token throws | `TOKEN_UNREADABLE` with the message of the exception |
| No token, nothing listens on the port (plain TCP connect, 3 s) | `NOT_RUNNING` |
| No token, something listens | `REJECTED`, "This installation has no token yet" |
| Token, `ping` answers 200 | `RUNNING` |
| Token, `ping` answers another status | `REJECTED`, "HTTP status 404" |
| Token, the connection is refused (`ConnectException`) | `NOT_RUNNING` |
| Token, a timeout (3 s) or another error | `NO_ANSWER` with the message |

The CLI in stage 2: `DropFileCliConfiguration` declares one `DaemonClient` bean and gets the `DaemonSecretStore` from the factory instead of its own eight bean methods (lines 63-134). `AbstractCommandHttpHandler` and `DaemonStartCommand` change their import, no other command changes. The probe and the starter are not used by the CLI: `BACKLOG.md` item 19 can use them later.

## 5. Module `dropfile-tui`

### 5.1 Packages

| Package | Contents | May use Spring | May use TamboUI |
|---|---|---|---|
| `com.evolution.dropfiletui` | main class: arguments, the context, exit code | yes | no |
| `.config` | settings, creation of all objects | yes | no |
| `.terminal` | opening the terminal, running the UI in it | yes | yes |
| `.app` | keys, frame, background tasks, refresh, message line | no | yes |
| `.component` | screens, table, dialogs, forms, keys | no | yes |
| `.file` | file picker and file access | no | yes |
| `.text` | cleaning, cutting and formatting of text | no | only `CharWidth` |
| `.daemon` | typed calls and the exception | no | no |
| `.screen` | the sections | no | yes |

Who may use whom: `screen` uses `app`, `component`, `file`, `text`, `daemon` and, of `config`, only `TuiApplicationProperties`; `terminal` uses `app`; `file` uses `app`, `component` and `text`; `app` uses `component` and `text`; `component` uses `text` only; `text` and `daemon` use no other package of the module. `DropFileTuiConfiguration` knows all packages, the main class only `terminal`.

### 5.2 Classes

| Class | Stage | Purpose |
|---|---|---|
| `DropFileTuiApplication` | 1 | `main`: arguments, the Spring context, exit code |
| `config.DropFileTuiConfiguration` | 1, beans up to 10 | creates all objects (5.4) |
| `config.TuiApplicationProperties` | 3 | the settings |
| `terminal.TerminalStarter` | 1 | opens the terminal with the first backend that works |
| `terminal.TerminalUi` | 1 | checks that there is a terminal, runs the UI, prints the error that ended it |
| `app.TuiApplication` | 1 | gives keys to the actions of the top screen; title, message and hints; list of actions; quit; pause; internal errors |
| `app.QuitDialog` | 5 | the question before files that wait are lost |
| `app.UiContext` | 1 | what every screen needs: screens, tasks, messages |
| `app.UiTask` | 1 | an event that carries a result to the UI thread |
| `app.BackgroundTasks` | 1 | runs blocking work |
| `app.AutoRefresh` | 1 | loads the same data again and again |
| `app.MessageLine` | 1 | one short text for 10 seconds |
| `component.Screen`, `component.ScreenStack`, `component.Focus` | 1 | what is open, and which element has the keyboard |
| `component.Shortcut`, `component.Action` | 1 | keys and what they do |
| `component.Sized`, `component.Button`, `component.PastedText` | 1 | small parts that the Toolkit does not have |
| `component.Column`, `component.DataTable`, `component.TableActions` | 1 | the table |
| `component.Dialog`, `component.ConfirmDialog`, `component.ChoiceDialog`, `component.ErrorDialog` | 1 | dialogs |
| `component.DetailsView` | 4 | full values of one object |
| `component.FormDialog` | 5 | the form of the Toolkit with buttons and the state "busy" |
| `component.ResultDialog` | 5 | the result for each row of an operation |
| `component.QrCode`, `component.Cycle` | 6 | QR code, "link 2 of 3" |
| `file.FileEntry`, `file.LocalFiles`, `file.FilePicker` | 1 | choosing a file |
| `text.DisplayText`, `text.Times` | 1 | safe and short text, times |
| `text.DisplaySize` | 5 | sizes for sorting |
| `daemon.DaemonException` | 3 | one exception for all calls |
| `daemon.DaemonApi` | 4, methods up to 10 | typed calls |
| `daemon.TrustedPeer` | 8 | a peer with its addresses |
| `screen.MenuScreen`, `screen.DaemonStartScreen`, `screen.Failures` | 3 | first screen, daemon not usable, how a failure is shown |
| `screen.LiveScreen`, `screen.InfoScreen`, `screen.DaemonScreen` | 4 | base of all sections, base of sections with one object, `daemon` |
| `screen.TableScreen`, `screen.DetailsScreen`, `screen.ShareScreen`, `screen.ShareAdds` | 5 | base of sections with a table, details of a row, `connections share` |
| `screen.QuickShareScreen` | 6 | `quickshare` |
| `screen.AccessScreen` | 7 | `connections access` |
| `screen.TrustedOutScreen`, `screen.CurrentScreen`, `screen.ConnectForm` | 8 | `connections trusted-out`, `current`, `connect` |
| `screen.BrowseScreen`, `screen.DownloadScreen` | 9 | `connections browse`, `connections download` |
| `screen.TrustedInScreen`, `screen.DiscoveryScreen`, `screen.TrafficScreen` | 10 | the other sections |

Two resources: `logback.xml` (stage 1, section 7) and `application.properties` (stage 3, `build-and-launch.md`, section 6).

### 5.3 Signatures

These signatures compile together and were driven by tests in a throw-away Spring Boot project on 2027-01-01 (all except `AccessScreen`, `CurrentScreen`, `BrowseScreen`, `TrustedInScreen`, `DiscoveryScreen` and `TrafficScreen`, which follow the same pattern). An implementer may change a private detail freely. A change of a public signature is made in this file in the same change.

**Start and settings**

```java
@SpringBootApplication
public class DropFileTuiApplication {
    public static void main(String[] args) { System.exit(start(args)); }
    /** Arguments and exit codes: build-and-launch.md, section 7. */
    static int start(String[] args);

    private static int startUi() {
        SpringApplication application = new SpringApplication(DropFileTuiApplication.class);
        application.setBannerMode(Banner.Mode.OFF);
        try (ConfigurableApplicationContext context = application.run()) {
            return context.getBean(TerminalUi.class).run();
        } catch (SpringApplication.AbandonedRunException e) {
            throw e; // the Maven goal process-aot calls main and ends the start this way
        } catch (Exception | LinkageError e) {
            // two lines on standard error, then 1
        }
    }
}

@Component
public class TuiApplicationProperties {
    @Nullable
    public final Path applicationHome;                      // #{systemProperties['dropfile.home']}; null: not started by the launcher
    public final Path daemonSecretsDirectory;               // ${dropfile.daemon.daemon-secrets.directory}
    public final Path daemonInstallationSeedDirectory;      // ${dropfile.daemon.installation-seed.directory}
    public final String daemonHost;                         // ${dropfile.daemon.host}
    public final int daemonPort;                            // ${dropfile.daemon.port}
    public final long daemonClientHttpRequestTimeoutMillis; // ${dropfile.tui.daemon.client.http.request-timeout-millis}
    // an @Autowired constructor with one @Value parameter per field, like cli/config/CliApplicationProperties.java
}
```

`@Nullable` is `jakarta.annotation.Nullable`, as in the CLI.

**Terminal**

```java
@Component
public class TerminalStarter {
    @Autowired
    public TerminalStarter();                           // Panama, then JLine 3
    TerminalStarter(List<BackendProvider> providers);   // for tests
    /**
     * Tries the providers in their order. If tamboui.backend or TAMBOUI_BACKEND is set, it takes
     * BackendFactory.create() of TamboUI instead, which reads both.
     *
     * @throws IllegalStateException "No terminal backend works here. panama: <reason>; jline3: <reason>"
     */
    public ToolkitRunner start(RenderErrorHandler errorHandler) throws Exception;
}

@Component
@RequiredArgsConstructor
public class TerminalUi {
    private final TerminalStarter starter;
    private final TuiApplication application;
    /** Blocks until the user quits. @return the exit code */
    public int run() throws Exception;
}
```

`TerminalUi.run` works in this order: no terminal -> the message of A2 and 1; `starter.start(application)`; `application.run(runner)`; the runner is closed, which restores the terminal; if `application.failure()` holds an error, its stack trace is printed and the result is 1, otherwise 0.

**Application frame**

```java
public record UiTask(Runnable action) implements Event { }

public record UiContext(ScreenStack screens, BackgroundTasks tasks, MessageLine messages) { }

public class TuiApplication implements RenderErrorHandler {
    /** @param unfinished names of the work that would be lost by leaving now */
    public TuiApplication(UiContext ui, Screen menu, Supplier<List<String>> unfinished, Clock clock);
    /** Connects focus, tasks and keys with the runner, opens the menu, and blocks until the user quits. */
    public void run(ToolkitRunner runner) throws Exception;
    public ErrorAction handle(RenderError error, ErrorContext context);    // A5
    public Optional<Throwable> failure();               // the error that ended the program
    // package-private, used by run and by the test harness:
    void open();                                        // pushes the menu
    void tick();                                        // gives a tick to the top screen, unless paused
    EventResult handle(Event event);                    // the only global handler, section 6
    Element element();                                  // the whole picture, built anew for every frame
    boolean quitting();
}

public class BackgroundTasks implements AutoCloseable {
    /** @param uiThread runs an action on the UI thread; in production it dispatches a UiTask */
    public void connect(Consumer<Runnable> uiThread);
    /** work runs in the background; exactly one of the two consumers runs on the UI thread, or none after cancel() */
    public <T> Task run(Callable<T> work, Consumer<T> onSuccess, Consumer<Throwable> onFailure);
    public void onUiThread(Runnable action);
    public void close();

    public interface Task { void cancel(); }
}

public class AutoRefresh<T> {
    public AutoRefresh(BackgroundTasks tasks, Duration period, Callable<T> load, Consumer<T> onLoaded, Consumer<Throwable> onFailed);
    public void tick(Instant instant);  // starts a load when none runs and the period is over
    public Instant now();               // the time of the last tick
    public void refreshNow();           // drops the running load and starts a new one
    public void stop();                 // drops the running load; no other one starts
}

public class MessageLine {
    public MessageLine(Clock clock);
    public void show(String message);
    public String text();               // empty 10 seconds after show
}
```

**Screens, keys and small parts**

```java
public interface Screen {
    String title();
    /**
     * The picture of this moment, built for every frame.
     * @param active false while a dialog lies above: then no element may be focusable or have a key handler
     */
    Element element(boolean active);
    String focus();                                     // id of the element that has the keyboard when the screen opens
    List<Action> actions();                             // what can be done here, in the order of the hints
    default String status();                            // ""; the line above the hints
    default boolean overlay();                          // false; true for dialogs
    default void opened();
    default void tick(Instant now);                     // only the top screen gets it
    default void closed();
}

/** The focus of the Toolkit. Its manager exists only while the terminal is open, so it is connected later. */
public class Focus {
    public void use(FocusManager manager);
    public boolean isOn(String id);
    public String id();
    public void moveTo(String id);
}

public class ScreenStack {
    public ScreenStack(Focus focus);
    public Focus focus();
    public void push(Screen screen);                    // stores the focus of the old top screen, calls opened()
    public void close(Screen screen);                   // also closes everything above it and gives the focus back; does nothing if it is not open
    public void closeToFirst();                         // back to the menu
    public Screen top();
    public Screen base();                               // the topmost screen that is not a dialog
    public int size();
}

public record Action(Shortcut shortcut, String name, boolean enabled, Runnable run) {
    public static Action hint(Shortcut shortcut, String name);   // only shown: the focused element uses the key itself
}

public enum Shortcut { /* values and keys: components.md, section 3 */
    public String label();                              // "Ctrl+N", for texts and the list of actions
    public String hint();                               // "^N", for the last line
    public boolean whileTyping();                       // true for combinations with Ctrl: they also work in a text field
    public boolean matches(KeyEvent key);
}

/** An element whose content depends on the space that it gets. preferredSize() is UNKNOWN. */
public class Sized extends StyledElement<Sized> {
    public Sized(Function<dev.tamboui.layout.Size, Element> content);
}

/** "[ label ]", reversed while it has the focus. The arrows move the focus like Tab and Shift+Tab; Enter is an action of the screen. */
public class Button extends StyledElement<Button> {
    public Button(String id, String label);
}

public class PastedText {
    public static void clean(TextInputState field);     // removes control characters, keeps the cursor; called before every frame
}
```

**Table**

```java
/** Priority 0 is always shown; of the others the largest number is hidden first. */
public record Column<T>(String title, int priority, int minWidth, int maxWidth, Fit fit,
                        Function<T, String> text, Comparator<T> order) {
    public enum Fit { END, MIDDLE }
}

public class DataTable<T> {
    public static final String ROWS = "table";          // id of the element with the rows
    /**
     * @param filterText   what the filter searches; several values are joined with a line break
     * @param groupOrder   comes before every other order: folders before files. A constant for "no groups"
     * @param marks        false for tables whose rows cannot be marked
     */
    public DataTable(Focus focus, List<Column<T>> columns, Function<T, String> id, Function<T, String> filterText,
                     Comparator<T> defaultOrder, Comparator<T> groupOrder, String emptyHint, boolean marks);
    public void showRows(List<T> rows);
    public void reset();                                // forgets rows, cursor, marks and filter: another folder
    public void showLoading();
    public void showError(String message);
    public List<Column<T>> columns();
    public void sortBy(Column<T> column);               // the same column again reverses the order
    public int sortIndex();                             // position of the column sorted by, 0 for the default order
    public void showOnly(Predicate<T> condition);       // a second filter that the screen sets
    public Optional<T> current();
    public Optional<T> row(String id);
    public String id(T row);
    public List<T> rows();                              // all loaded rows, also hidden ones
    public List<T> selection();                         // the marked rows, or the current one if none is marked
    public int markedCount();
    public int visibleCount();
    public int hiddenSelectionCount();                  // marked rows that a filter hides
    public void clearMarks();
    public void moveTo(String id);
    public boolean marks();
    public void openFilter();                           // gives the filter field the focus
    public void closeFilter();                          // leaves the field, the filter stays
    public void clearFilter();                          // leaves the field and shows all rows
    public boolean filterFocused();
    public boolean filtered();                          // the filter has a text
    public void toggleMark();
    public void toggleVisibleMarks();
    /** The rows and, in the last line, filter and position. The rows take the movement keys while they have the focus. */
    public StyledElement<?> element(boolean active);
}

/** The actions that every table has: mark, mark all, filter, sort, and Esc for an applied filter. */
public class TableActions<T> {
    public TableActions(DataTable<T> table, ScreenStack screens);
    /**
     * The actions of the screen around those of the table. While the filter field has the focus, Enter keeps the filter,
     * Esc clears it, and of the others only those with Ctrl stay.
     */
    public List<Action> list(List<Action> before, List<Action> after);
}
```

**Dialogs, forms and details.** All dialogs are screens with `overlay() == true`. They close themselves; a form is closed by its owner after success.

```java
public abstract class Dialog implements Screen {
    protected Dialog(String title);
    /** @param size the room for the content; the box is as high as its content, and at most as high as this */
    protected abstract dev.tamboui.toolkit.elements.Column content(dev.tamboui.layout.Size size);
}
public class ConfirmDialog extends Dialog {
    public ConfirmDialog(ScreenStack screens, String title, String question, List<String> names, int hiddenByFilter, Runnable onYes);
}
public class ChoiceDialog extends Dialog {
    public ChoiceDialog(ScreenStack screens, String title, List<String> notes, List<String> options, int initial, IntConsumer onChosen);
}
public class ErrorDialog extends Dialog {
    public ErrorDialog(ScreenStack screens, String what, String message, Throwable failure);
}
public class ResultDialog extends Dialog {
    public ResultDialog(ScreenStack screens, String title, List<Line> lines);
    /** @param result one or two words, at most 12 characters; @param failure the reason, null when there is nothing more to tell */
    public record Line(String id, String name, String result, boolean failed, Throwable failure) { }
}
/** The form of the Toolkit above two buttons. The values are in the FormState of the owner. */
public class FormDialog extends Dialog {
    /**
     * @param fields     adds the fields that are visible now; it runs for every frame. A field that is not added is neither drawn nor checked
     * @param firstField the field that has the focus first; null for the submit button, for forms whose defaults are usually right
     */
    public FormDialog(ScreenStack screens, String title, List<String> notes, FormState values, UnaryOperator<FormElement> fields,
                      String submitLabel, String firstField, Runnable onSubmit);
    /** Shows the text in place of the fields while the submitted work runs. Enter and Esc then close the form and run cancel. */
    public void showBusy(String text, Runnable cancel);
    public void showReady();                            // brings the fields back after a failure; they keep their values
}
public class DetailsView {
    public static final String TEXT = "details";        // id of the element with the text
    public sealed interface Part permits Value, Note, Picture { }
    public record Value(String label, String text) implements Part { }   // cut exactly, to be copied
    public record Note(String text) implements Part { }                  // a sentence, wrapped at words
    public record Picture(QrCode code) implements Part { }  // Picture from stage 6
    /** @param actions the actions of the screen that use Tab and Shift+Tab: otherwise the Toolkit moves the focus with them */
    public DetailsView(List<Action> actions);
    public void show(List<Part> parts);
    public Element element(boolean active);             // takes the movement keys for scrolling
}
public class QrCode {
    public QrCode(String text);
    public int columns();
    public int lines();
    public String line(int index);
}
public class Cycle {
    public void next();
    public void previous();
    public int index(int size);
}
```

A form is built from `FormField` objects, which keep the values. `FormDialog` draws them and checks the visible ones on submit:

```java
FormField.Check secure = new FormField.Check("Secure (ZIP with a password)", true);
FormField password = new FormField.Text("Password", "", true).visibleWhen(secure::value);
```

The implemented `DetailsScreen` takes the `UiContext` as its first argument.

**Files**

```java
public record FileEntry(Path path, String name, Kind kind, long size, Instant modified, boolean hidden) {
    public enum Kind { DIRECTORY, FILE, OTHER, BROKEN_LINK, NOT_READABLE }
}

/** Everything except home, remember and resolve blocks: only for background threads. */
public class LocalFiles {
    /** @param termux true when the environment variable TERMUX_VERSION is set */
    public LocalFiles(Path home, boolean termux);
    public boolean storageMissing();                    // Termux without ~/storage
    public Path home();
    public void remember(Path directory);
    public Path start();                                // the last folder, or its nearest parent that exists, or home
    public List<FileEntry> drives();
    public List<FileEntry> read(Path directory, IntConsumer progress) throws IOException, InterruptedException;
    public Path resolve(String text, Path base) throws InvalidPathException;
    public Completion complete(String text, Path base) throws IOException, InvalidPathException;
    public record Completion(String text, int matches) { }
}

public class FilePicker implements Screen {
    public enum Mode { FILE, FILE_OR_DIRECTORY }
    /** onChosen runs after the picker has closed itself; cancelling calls nothing */
    public FilePicker(String title, Mode mode, LocalFiles files, UiContext ui, Consumer<Path> onChosen);
}
```

**Text.** Stateless utility classes with static methods, which the code style allows.

```java
public class DisplayText {
    public static String clean(String value);           // null gives ""
    public static int width(String value);
    public static String fitEnd(String value, int width);     // "long na…"
    public static String fitStart(String value, int width);   // "…/docs/2026"
    public static String fitMiddle(String value, int width);  // "Annual rep…igned).pdf"
    public static List<String> wrap(String value, int width);      // cuts anywhere, for values to copy
    public static List<String> wrapWords(String value, int width); // for sentences
}
public class Times {
    public static String minutes(Instant instant);      // 2026-12-31 18:20, local time; null gives ""
    public static String exact(Instant instant);        // 2026-12-31 18:20:07 +02:00
    public static String left(Instant until, Instant now); // "9:41" or "expired"
}
public class DisplaySize {
    public static double bytes(String text);            // "2.41MB" as a number; -1 for anything else
}
```

**Daemon calls.** `DaemonApi` wraps `DaemonClient`, turns a body into a DTO and every failure into a `DaemonException`. All methods block and throw `DaemonException`. The method for each command is in `commands.md`.

```java
public class DaemonException extends Exception {
    public enum Kind { UNAVAILABLE, REFUSED, TIMEOUT, UNEXPECTED }
    public DaemonException(Kind kind, String message, Throwable cause);
    public Kind kind();
}

/** @param nodeFingerprint the fingerprint that discovery shows for the same peer
    @param addresses one row of the daemon per address, the last seen first; never empty */
public record TrustedPeer(String fingerprint, String nodeFingerprint, boolean current, List<HandshakeApiTrustOutResponseDTO> addresses) { }

public class DaemonApi {
    public DaemonApi(DaemonClient client, ObjectMapper objectMapper);
    // stage 4
    public DaemonInfoResponseDTO info();
    public void shutdownDaemon();                       // never named shutdown: 5.4
    public void resetCaches();
    public void collectGarbage();
    // stage 5
    public List<ApiConnectionsShareLsResponseDTO> shares();
    public void share(Path file, String alias, Long timeoutMillis);     // null alias: the file name; null timeout: the daemon's limit
    public ApiBatchOperationResult removeShares(Collection<String> ids);
    public void removeAllShares();
    // stage 6
    public List<ApiQuickShareLsResponseDTO> quickShares();
    public ApiQuickShareLsResponseDTO quickShare(Path path, boolean singleUse, boolean secure, String password); // null: the daemon makes one
    public ApiBatchOperationResult removeQuickShares(Collection<String> ids);
    public void removeAllQuickShares();
    // stage 7
    public List<ApiConnectionsAccessInfoResponseDTO> accessKeys();
    public ApiConnectionsAccessInfoResponseDTO generateAccessKey();
    public ApiBatchOperationResult removeAccessKeys(Collection<String> ids);
    public void removeAllAccessKeys();
    // stage 8
    public List<TrustedPeer> trustedOut();
    public void connect(String address, String accessKey);
    public void connectKnown(String address, String fingerprint);
    public void connectCurrent(String address);
    public void reconnect(String fingerprint);
    public void disconnect(String fingerprint);
    public void disconnectAll();
    public void ping(String fingerprint);
    // stage 9
    public List<ApiConnectionsBrowseLsResponseDTO> remoteFiles();
    public ApiConnectionsBrowseGetResponseDTO download(String fileId, String filename); // null: the name of the peer
    public List<ApiDownloadLsDTO.Response> downloads();
    public ApiBatchOperationResult killDownloads(Collection<String> operations);
    public void killAllDownloads();
    // stage 10
    public List<HandshakeApiTrustInResponseDTO> trustedIn();
    public void revoke(String fingerprint);
    public void revokeAll();
    public List<ApiConnectionsDiscoveryLsResponseDTO> discovered();
    public List<TunnelTrafficResponseDTO> traffic();
}
```

Methods with a collection of ids send at most 1000 ids per request and merge the answers: the daemon cuts a request body at 131072 bytes (`dropfile.daemon.server.servlet.input.stream.limit.max`, `dropfile-daemon/src/main/resources/application.properties:49`), and 1000 ids of 64 characters need 77 KB.

The `ObjectMapper` of the TUI is `new ObjectMapper().registerModule(new JavaTimeModule())`. The one of the CLI writes times in its own format (`cli/config/DropFileCliConfiguration.java:45-61`) and is not reused.

**Sections**

```java
/** Data that is loaded again and again, and keys that change something in the daemon. */
public abstract class LiveScreen<D> implements Screen {
    protected interface VoidCall { void execute() throws DaemonException; }
    protected LiveScreen(String title, UiContext ui, Failures failures, Duration period, Callable<D> load);
    protected abstract void show(D data);
    protected abstract void showError(String message);  // the first load failed
    /** Runs a call the user asked for; busy() is true meanwhile; then the data is loaded again. */
    protected <R> void run(String what, Callable<R> call, Consumer<R> onSuccess);
    protected void execute(String what, String done, VoidCall call);  // shows done in the message line
    protected boolean busy();
    protected UiContext ui();
    protected void refreshNow();
}

public abstract class InfoScreen<D> extends LiveScreen<D> {
    protected InfoScreen(String title, UiContext ui, Failures failures, Duration period, Callable<D> load);
    protected abstract List<DetailsView.Part> parts(D data);   // an empty list shows hint()
    protected abstract String hint();
    protected D data();
}

public abstract class TableScreen<T> extends LiveScreen<List<T>> {
    protected interface BatchCall { ApiBatchOperationResult execute(Collection<String> ids) throws DaemonException; }
    protected interface RowCall { void execute(String id) throws DaemonException; }
    /** @param name what a person calls the row, for dialogs and results */
    protected TableScreen(String title, UiContext ui, Failures failures, Duration period, Callable<List<T>> load,
                          DataTable<T> table, Function<T, String> name);
    protected abstract List<Action> sectionActions();
    protected DataTable<T> table();
    public Optional<T> row(String id);
    protected void confirmBatch(String what, String question, String done, BatchCall call);  // one call for all chosen rows
    protected void confirmEach(String what, String question, String done, RowCall call);     // one call per chosen row
    protected void confirmAll(String what, String question, String done, VoidCall call);     // everything, whatever is marked
    protected void runEach(String what, String done, Map<String, String> names, RowCall call); // no question
    protected Map<String, String> names(List<T> rows);                                       // id -> name, in table order
}

/** Full values of one row. It passes ticks to the table below, so the values stay fresh. */
public class DetailsScreen<T> implements Screen {
    public DetailsScreen(String title, TableScreen<T> table, String id, T row, Function<T, List<DetailsView.Part>> parts, List<Action> actions);
}

public class Failures {
    public Failures(UiContext ui, Supplier<DaemonStartScreen> startScreen);
    public void show(String what, Throwable failure);   // for something the user asked for
    public boolean isUnavailable(Throwable failure);
    public void openStartScreen();                      // does nothing if it is already on top
    public DaemonStartScreen startScreen();             // a new one, for the menu entry "daemon start"
    public String text(Throwable failure);
}

public class MenuScreen implements Screen {
    public MenuScreen(UiContext ui, DaemonProbe probe, List<Entry> entries, Failures failures);
    public record Entry(String name, String description, Supplier<Screen> screen) { }
}

public class DaemonStartScreen implements Screen {
    public DaemonStartScreen(UiContext ui, TuiApplicationProperties properties, DaemonProbe probe, Optional<DaemonStarter> starter);
}

public class DaemonScreen extends InfoScreen<DaemonInfoResponseDTO> {
    public DaemonScreen(UiContext ui, DaemonApi daemon, Failures failures, TuiApplicationProperties properties);
}

/** Shares files one after another. It belongs to the application and not to the screen, so leaving the section does not stop it. */
public class ShareAdds {
    public ShareAdds(UiContext ui, DaemonApi daemon, Failures failures, Clock clock);
    public void add(Request request);
    public List<String> unfinished();
    public String status();                             // "Adding report.pdf, SHA-256, 0:35, 2 waiting"
    public record Request(Path file, String alias, Long timeoutMillis) { }
}

public class ShareScreen extends TableScreen<ApiConnectionsShareLsResponseDTO> {
    public ShareScreen(UiContext ui, DaemonApi daemon, Failures failures, LocalFiles files, ShareAdds adds);
}
public class QuickShareScreen extends TableScreen<ApiQuickShareLsResponseDTO> {
    public QuickShareScreen(UiContext ui, DaemonApi daemon, Failures failures, LocalFiles files, Clock clock);
}
public class AccessScreen extends TableScreen<ApiConnectionsAccessInfoResponseDTO> {
    public AccessScreen(UiContext ui, DaemonApi daemon, Failures failures, Clock clock);
}
public class TrustedOutScreen extends TableScreen<TrustedPeer> {
    public TrustedOutScreen(UiContext ui, DaemonApi daemon, Failures failures);
}
public class CurrentScreen extends InfoScreen<List<TrustedPeer>> {
    public CurrentScreen(UiContext ui, DaemonApi daemon, Failures failures);
}
/** The form of `connections connect`. It stays open until the peer has answered. */
public class ConnectForm {
    /** @param peer a known peer that gets the address without an access key; @param hasCurrent false hides "current peer" */
    public ConnectForm(UiContext ui, DaemonApi daemon, Failures failures, String address, Optional<TrustedPeer> peer,
                       boolean hasCurrent, Runnable onConnected);
    public void open();
}
public class BrowseScreen extends TableScreen<ApiConnectionsBrowseLsResponseDTO> {
    public BrowseScreen(UiContext ui, DaemonApi daemon, Failures failures);
}
public class DownloadScreen extends TableScreen<ApiDownloadLsDTO.Response> {
    public DownloadScreen(UiContext ui, DaemonApi daemon, Failures failures);
}
public class TrustedInScreen extends TableScreen<HandshakeApiTrustInResponseDTO> {
    public TrustedInScreen(UiContext ui, DaemonApi daemon, Failures failures);
}
public class DiscoveryScreen extends TableScreen<ApiConnectionsDiscoveryLsResponseDTO> {
    public DiscoveryScreen(UiContext ui, DaemonApi daemon, Failures failures);
}
public class TrafficScreen extends TableScreen<TunnelTrafficResponseDTO> {
    public TrafficScreen(UiContext ui, DaemonApi daemon, Failures failures);
}
```

Functions of a column (`row -> name(row)`) that a section passes to `super(...)` have to be static, because no instance exists yet. That is the one place in this module where a static helper is needed; everything else follows the rule of `CLAUDE.md`.

### 5.4 How the objects are created

`TuiApplicationProperties`, `TerminalStarter` and `TerminalUi` are `@Component` classes. Everything else that lives as long as the program is a `@Bean` method of `DropFileTuiConfiguration`:

| Bean | Stage | How |
|---|---|---|
| `Clock` | 1 | `Clock.systemDefaultZone()` |
| `LocalFiles` | 1 | with the system property `user.home`, and whether the environment variable `TERMUX_VERSION` is set |
| `BackgroundTasks` | 1 | Spring calls its `close()` |
| `Focus` | 1 | |
| `UiContext` | 1 | with `new ScreenStack(focus)`, the tasks and `new MessageLine(clock)` |
| `TuiApplication` | 1 | with the `UiContext`, the first screen (in stages 1 and 2 the prototype, then `MenuScreen`), the unfinished work (`List::of`, from stage 5 `shareAdds::unfinished`) and the clock |
| `HttpClient` | 3 | `HttpClient.newHttpClient()`, `@Bean(destroyMethod = "shutdownNow")` |
| `ObjectMapper` | 3 | `new ObjectMapper().registerModule(new JavaTimeModule())` |
| `DaemonClientSettings`, `DaemonSecretStore`, `DaemonClient`, `DaemonProbe` | 3 | from the settings; the store from `DaemonSecretStoreFactory` |
| `Failures` | 3 | its supplier creates a `DaemonStartScreen` each time; that gets a `DaemonStarter` only if `applicationHome` is not null, with `windows` true when the system property `os.name` starts with `Windows` |
| `MenuScreen` | 3 | with the entries of `commands.md`, section 4. The supplier of an entry creates the section each time it is opened, so a section starts without marks and filter |
| `DaemonApi` | 4 | |
| `ShareAdds` | 5 | |

Rules for the beans. Each was learned from a fault of the prototype:

- Spring calls a public method without arguments that is named `close` or `shutdown` when it closes the bean. A method `DaemonApi.shutdown()` stopped the daemon whenever the user left `dropft`. So no bean class has such a method, except to free what belongs to it, like `BackgroundTasks.close()`.
- `HttpClient.close()`, which Spring would call, waits for open requests: leaving `dropft` did not end within 30 seconds. With `shutdownNow` it took 0.07 s.
- The check for a terminal stands in `TerminalUi.run`, after the context was created, and not in `main`. The Maven goal `process-aot` calls `main` during the build, where there is no terminal, and ends the start itself with an `AbandonedRunException`, which `main` must let through.

## 6. Data flow and threads

| Thread | What it does | What it must not do |
|---|---|---|
| UI thread (the main thread, inside `ToolkitRunner.run`) | handles events, changes the state of screens, builds and draws the picture | network, file system, waiting |
| background threads (cached pool of platform daemon threads, named `dropfile-tui-background`) | daemon calls, reading folders, starting the daemon | touch a screen, a table, the focus or the stack |
| the scheduler thread of TamboUI | asks for a tick every 250 ms | everything else |
| threads of `HttpClient` | network I/O of the JDK | not ours |

**Keys.** The `EventRouter` of the Toolkit gives a key to one after another until someone answers `HANDLED`:

1. the element that has the focus: a text field, the rows of a table, a list, a button, a scrolling text;
2. Tab and Shift+Tab move the focus. They never come further;
3. `TuiApplication.handle`, the only global handler. It answers `HANDLED` to every key, so no other element sees one.

`TuiApplication` then does the first that applies: the quit keys quit, or ask (K9); in a window that is too small nothing else happens; the first action of the top screen whose shortcut matches runs; on a full screen Ctrl+G and Enter open the list of actions, and Esc closes the screen or, on the first screen, quits like the quit keys (`components.md`, sections 1 and 3).

**Other events**

| Event | What happens |
|---|---|
| `UiTask` | `TuiApplication.handle` runs its action |
| `PasteEvent` | goes only to the element that has the focus |
| a new size of the window | `ToolkitRunner` draws again, no handler sees it |
| anything else | ignored |

After every handled event `TuiApplication.element()` builds the picture anew. State that has to live longer is in the fields of the screens.

**Ticks.** The ticks of TamboUI are switched off (`noTick()`), because its `TickEvent` only redraws and reaches no handler. Instead `ToolkitRunner.scheduleWithFixedDelay` sends a `UiTask` every 250 ms. At most one of them waits, so a slow terminal does not collect them. The top screen gets `tick`, unless the TUI is paused (A14).

**When the pause starts.** The focused element tells nobody about the keys that it uses. So `TuiApplication` counts every frame that was not caused by a `UiTask` as input of the user. A new size of the window counts too.

**Refresh.** `LiveScreen.tick` -> `AutoRefresh.tick`: no load runs and the period is over -> `BackgroundTasks.run(load)` -> the background thread calls `DaemonApi` -> the result comes back as a `UiTask` -> `show(data)` -> `DataTable.showRows`, which keeps cursor, marks, filter and order.

**An operation.** Key -> action -> dialog or form -> `LiveScreen.run`: the status line shows "share rm...", actions that change data are disabled -> background call -> back on the UI thread: `busy()` ends, the running load is dropped because its rows are older than the operation, a new load starts, the result is shown.

**Choosing a file.** Action -> `FilePicker` on the stack -> folders are read by background tasks -> the picker closes itself and calls `onChosen` on the UI thread -> the section opens its form.

**Cancelling.** `Task.cancel()` interrupts the thread and drops the result. Interrupting a daemon call aborts the HTTP request, not the work in the daemon. A result that arrives for a closed screen changes nothing visible, except results of operations, which are always shown.

## 7. Errors

`DaemonApi` maps what `DaemonClient` does to four kinds:

| What `DaemonClient` does | Kind | Message |
|---|---|---|
| `ConnectException`, `HttpConnectTimeoutException`, `NoSuchElementException` (no token) | `UNAVAILABLE` | The daemon is not running |
| another `RuntimeException` (the token cannot be decrypted or read) | `UNAVAILABLE` | The daemon token cannot be read: <reason> |
| status 404 | `UNAVAILABLE` | The daemon is starting or does not accept the token |
| status 400 | `REFUSED` | the text of the answer, or "The daemon refused without a reason" |
| `IOException` whose cause is an `HttpTimeoutException` | `TIMEOUT` | The daemon did not answer in time. It may still be working on the request |
| any other `IOException` or status, or JSON that cannot be read | `UNEXPECTED` | the message; "HTTP status 503 ..."; "The answer of the daemon cannot be read" |

Where a failure is shown:

| Where it happens | What the user sees |
|---|---|
| An operation, kind `UNAVAILABLE` | the screen `daemon start` (`commands.md`, section 5) |
| An operation, any other kind | `ErrorDialog` with "Details" (the stack trace) |
| One row of an operation on several rows | a line in `ResultDialog`; Enter shows the reason |
| The first load of a section | the text in the table area, "Error: ..." |
| A later load | the old rows stay; the status line says "Not updated since 18:20:07: <reason>" |
| A load, kind `UNAVAILABLE` | as above, and the screen `daemon start` opens |
| The file picker | a message; the folder that was open stays open |
| An exception in a key handler, in a `UiTask` or while drawing | `ErrorDialog` "Internal error"; the program goes on |
| Another one while this dialog is on top | the terminal is restored, the stack trace goes to standard error, exit code 1 |
| The start: settings, context, no working backend | two lines on standard error, exit code 1 (`build-and-launch.md`, section 7) |

There is no log file, and nothing may be written to the terminal while the UI is open: a line of Spring, JLine or the JDK in the middle of the screen would destroy it. `src/main/resources/logback.xml` switches logging off:

```xml
<configuration>
    <appender name="NONE" class="ch.qos.logback.core.helpers.NOPAppender"/>
    <root level="OFF">
        <appender-ref ref="NONE"/>
    </root>
</configuration>
```

Messages of `java.util.logging` go the same way, because Spring Boot connects it with logback. The banner is switched off in `main`. The CLI does both with keys in its `application.properties` (`:2-3`). That is not enough here: a file in `conf/` replaces the resource as a whole, so a file without these keys would bring banner and log back, and a missing file makes Spring print its failure report before the keys are read (both seen with the prototype).

## 8. Secrets and text from outside

| Value | Where it may appear |
|---|---|
| Daemon token | nowhere |
| Access key that is typed | a masked field; then only in the request |
| Access key that was generated | only in the details of `connections access` |
| Quickshare password that is typed | a masked field; then only in the request |
| Quickshare password, typed or generated | only in the details of `quickshare`, as `dropf quickshare show` does |

- No DTO that holds a secret (`ApiHandshakeRequestDTO`, `ApiQuickShareAddRequestDTO`, `ApiQuickShareLsResponseDTO`, `ApiConnectionsAccessInfoResponseDTO`) may be turned into text with `toString()` or put into an exception, because records print all their fields.
- `dropft` takes no secret on the command line (`CLAUDE.md`, "Machines shared with other users").
- File names, aliases, paths and error texts can come from a peer. Everything that is drawn and is not a constant of the TUI goes through `DisplayText.clean`: control, format, surrogate, private-use and unassigned characters and the line and paragraph separators (the types of `Character.getType`) become U+FFFD, so an escape sequence or a right-to-left override cannot reach the terminal. The zero-width characters U+200C and U+200D and the variation selectors U+FE00 to U+FE0F are dropped, because terminals disagree about their width. The rest is normalized to NFC. TamboUI does not do this. The daemon does not either: a shared file whose name held ESC and U+202E came back unchanged from `share ls`.

## 9. TamboUI 0.7.0: what the implementer needs to know

Maven group `dev.tamboui`, version 0.7.0 (2026-11-09), MIT license. Sources: <https://github.com/tamboui/tamboui>, tag `v0.7.0`; documentation: <https://tamboui.dev>. Version 0.7.0 is what everything below was checked with. A newer version is a separate change after stage 12.

### 9.1 Artifacts

| Artifact | Scope | Why |
|---|---|---|
| `tamboui-toolkit` | compile | `Toolkit`, `ToolkitRunner` and the elements; brings `tamboui-tui`, `tamboui-widgets`, `tamboui-css` and `tamboui-core` |
| `tamboui-panama-backend` | compile | first backend |
| `tamboui-jline3-backend` | compile | second backend; brings `org.jline:jline` 3.30.17 |
| `tamboui-core` with classifier `test-fixtures` | test | `TestBackend`; the version and the classifier have to be written out |

### 9.2 Types in use

| Package | Types |
|---|---|
| `dev.tamboui.toolkit` | `Toolkit` |
| `dev.tamboui.toolkit.app`, `.event`, `.focus` | `ToolkitRunner`; `EventResult`; `FocusManager` |
| `dev.tamboui.toolkit.element` | `Element`, `StyledElement`, `RenderContext`, `Size` |
| `dev.tamboui.toolkit.elements` | `Column`, `Row`, `ListElement`, `RichTextAreaElement`, `FormElement` |
| `dev.tamboui.widgets` | `form.FormState`, `form.FieldType`, `form.Validators`; `input.TextInputState`; `table.Row`, `table.TableState`; `common.ScrollBarPolicy` |
| `dev.tamboui.tui` | `TuiConfig`; `event.Event`, `event.KeyEvent`, `event.KeyCode`; `bindings.BindingSets`, `bindings.Bindings`, `bindings.Actions`; `error.RenderErrorHandler`, `error.RenderError`, `error.ErrorContext`, `error.ErrorAction` |
| `dev.tamboui.layout`, `.style`, `.text` | `Rect`, `Size`, `Constraint`, `Margin`; `Style`, `Color`; `CharWidth`, `Line`, `Text` |
| `dev.tamboui.terminal`, `dev.tamboui.backend` | `Frame`, `Backend`, `BackendProvider`, `BackendFactory`; `panama.PanamaBackendProvider`, `jline3.JLineBackendProvider` |
| only in tests | `terminal.TestBackend`, `buffer.Buffer`, `toolkit.element.DefaultRenderContext`, `toolkit.element.ElementRegistry`, `toolkit.event.EventRouter`, `tui.event.PasteEvent`, `tui.event.KeyModifiers` |

`Size`, `Column` and `Row` exist twice. Our own code uses `dev.tamboui.layout.Size`; `dev.tamboui.toolkit.element.Size` is only the result of `preferredSize`. `Column` and `Row` of `dev.tamboui.toolkit.elements` arrange elements; `dev.tamboui.widgets.table.Row` is a line of a table, and `Column` of the package `component` describes one of its columns.

### 9.3 Calls that work

```java
// TerminalStarter: without the quit keys (q, Ctrl+C) and the debug overlay (Ctrl+Shift+F12) of TamboUI
Bindings bindings = BindingSets.defaults().toBuilder().unbind(Actions.QUIT).unbind(Actions.TOGGLE_DEBUG_OVERLAY).build();
ToolkitRunner runner = ToolkitRunner.create(TuiConfig.builder().backend(provider.create()).noTick().bracketedPaste(true)
        .bindings(bindings).errorHandler(errorHandler).build());

// TuiApplication.run
ui.screens().focus().use(runner.focusManager());
ui.tasks().connect(action -> runner.tuiRunner().dispatch(new UiTask(action)));   // dispatch: from any thread
runner.eventRouter().addGlobalHandler(event -> {
    EventResult result = handle(event);
    if (quitting) {
        runner.quit();
    }
    return result;
});
runner.scheduleWithFixedDelay(this::requestTick, Duration.ofMillis(250));        // runs on the scheduler thread
open();
runner.run(this::element);                                                       // blocks until quit()

// the frame, with a dialog above the screen
Toolkit.column(
        Toolkit.row(Toolkit.text(title).fill(), Toolkit.text(marker)).bold().length(1),
        Toolkit.stack(base.element(false), top.element(true)).fill(),
        Toolkit.text(message).length(1),
        Toolkit.text(hints).dim().length(1));

Toolkit.dialog(" " + title + " ", content.margin(Margin.horizontal(1))).width(60);

ListElement<?> options = Toolkit.list(lines).id("options").focusable().autoScroll().selected(0)
        .highlightSymbol("").highlightStyle(Style.EMPTY.reversed()).scrollbar(ScrollBarPolicy.AS_NEEDED);
int chosen = options.selected();

Toolkit.table().header(Row.from("Name", "Size").style(Style.EMPTY.bold())).rows(visibleRows)
        .widths(Constraint.length(30), Constraint.length(9)).columnSpacing(1)
        .state(tableState).highlightStyle(Style.EMPTY.reversed()).highlightSymbol("");

Toolkit.textInput(state).id("filter").onKeyEvent(key -> EventResult.UNHANDLED);  // gets only keys that the field does not use

Toolkit.form(values).labelWidth(13).fieldSpacing(0).arrowNavigation(true).submitOnEnter(true).validateOnSubmit(false).onSubmit(_ -> submit())
        .field("address", "Address", Validators.required("Address cannot be empty"))
        .field("way", "Connect with", FieldType.SELECT);

RichTextAreaElement area = Toolkit.richTextArea().id("details");
area.focusable(active).text(Text.from(lines));
```

### 9.4 Traps

| Behavior | What to do |
|---|---|
| If two elements have the same id, the first one gets the keys, also when it is only visible behind a dialog. | `element(false)` draws nothing focusable and sets no key handler. Ids of dialogs differ from those of screens. |
| Elements are built anew for every frame, but `ListElement` and `RichTextAreaElement` hold their selection and scroll position themselves. | Create these two once per screen. The same goes for `TextInputState`, `FormState` and `TableState`. |
| An id can be set only once on an element. | Set it where the element is created. |
| A focused element that is missing in a frame loses the focus to the first focusable one. | `ScreenStack` stores the focus of a screen and sets it again when the screen above is closed. |
| Tab never reaches the global handler. | Where Tab is an action (next link, complete a name), the focused element handles it with `onKeyEvent`. |
| Enter in a text field of a form is always used up by the field. On a checkbox Enter toggles like Space. A choice uses all four arrows. | `submitOnEnter(true)` with `onSubmit`. What each key does is in F2 of `components.md`. |
| `onSubmit` of the form also runs when a check failed, if `validateOnSubmit` is false. | `FormDialog` checks itself and puts the focus on the first field with a problem (`form-field-<name>` is its id). |
| The text area takes Left and Right too. | The buttons of `ErrorDialog` keep these two for themselves before they pass a key to the text. |
| A dialog is as high as the preferred heights of its children together; an element of unknown height counts as one line. | `length(n)` on the element itself. On a column around it, the rows of a table in a dialog are not drawn. |
| `runOnRenderThread` runs an action but does not redraw. | Dispatch an own `Event` (`UiTask`) and answer `HANDLED`. |
| Exceptions of key handlers, of runnables and of drawing all end in the `RenderErrorHandler`, which by default quits. | `TuiApplication` is this handler (A5). |
| `KeyEvent.isSelect()`, `isConfirm()`, `isQuit()` depend on key bindings; "select" is Enter and also Space. | `Shortcut` compares key codes and characters. |
| Ctrl+C is a normal key event, not a signal. | It is a key of `Shortcut.QUIT`. |
| Without a terminal the Panama backend throws, JLine draws a 0x0 screen without an error. | Do not start if `System.console() == null \|\| !System.console().isTerminal()` (A2). |
| Native access: `LinkageError` is possible, not only exceptions. | Catch `Exception` and `LinkageError` when a backend is created. |
| The table widget needs 107 ms per frame with 10,000 rows, and less than 1 ms with the visible ones only. | Give it only the visible window (T3 in `components.md`). |
| The table cuts long cells without a sign, and its own ellipsis in the middle loses the extension. | Cut the text before (`DisplayText.fitMiddle`). |
| A paste arrives as one `PasteEvent` with the line breaks of the clipboard, and the field inserts them. JLine on Windows gives single keys instead, and a line break is then an Enter. | `PastedText.clean` before every frame. For JLine on Windows nothing can be done; it is only the second choice. |
| An escape sequence that the network splits by more than 50 ms is read as Esc and letters. | Nothing can be done in the TUI. On a very slow SSH line an arrow key can act as Esc. |
| JLine logs a warning when `infocmp` is missing. | Logging is switched off (section 7). |
| Only the 16 ANSI colors are safe: RGB colors are wrong in some terminals (TamboUI issue 597). | `Style.EMPTY` with bold, dim, underlined, reversed; colors only for the QR code. |

### 9.5 Checked and not checked

| Environment | State |
|---|---|
| Termux on a phone | **works, checked by the maintainer** with a large TamboUI prototype |
| Windows 11 pseudo console, the Spring Boot jar, both backends: first frame, keys, dialogs, leaving, the end after a screen that cannot be drawn | works |
| Windows 11 pseudo console, an earlier prototype, both backends: resize, Japanese text, masked input | works |
| Alpine 3.23 (musl), Java 25, tmux, an earlier prototype without Spring, both backends | works |
| Which combinations with Ctrl arrive: a plain Linux terminal, tmux, GNU screen, the Windows pseudo console | tried, see `components.md`, section 3 |
| Windows Terminal, classic Windows console | **not checked**, stage 1 |
| Linux with glibc in a desktop terminal, and the Spring Boot jar on any Linux | **not checked**, stage 1 |
| macOS Terminal | **not checked**, stage 1 |
| SSH from Windows and from a phone | **not checked**, stage 1 |
| Git Bash window (mintty) on Windows | **not checked**, stage 1; a Windows program may see no terminal there, then the message of A2 appears |

TamboUI issues to watch: 669 (missed resize events on Windows; every draw asks the terminal for its size, so the next tick corrects the picture), 220 (Windows support is not complete), 597 (RGB colors).

## 10. Requirements

| # | Stage | Requirement | Check |
|---|---|---|---|
| A1 | 1 | `dropfile-tui` is a Spring Boot application with the parent, the plugins and the jar of `dropfile-cli`. It does not depend on `dropfile-cli` or picocli and has no web server. | `mvn -pl dropfile-tui -am dependency:tree` shows neither of them and no `spring-boot-starter-web*` |
| A2 | 1 | If standard input or output is not a terminal, `dropft` prints "dropft needs a terminal. Its input and output cannot be redirected" to standard error and exits with code 1 without changing the terminal. | `DropFileTuiApplicationTest`: `start` without arguments returns 1, standard error holds this line only, standard output is empty (so no banner either); by hand: `dropft > file`, `echo x \| dropft` |
| A3 | 1 | The terminal is opened with the Panama backend; if that throws an `Exception` or a `LinkageError`, with JLine 3; if both fail, the message names both reasons and the exit code is 1. If `tamboui.backend` or `TAMBOUI_BACKEND` is set, only the backend named there is used. | `TerminalStarterTest` with failing providers; by hand with `TAMBOUI_BACKEND=jline3` |
| A4 | 1 | After the end of the program, also when an error ended it, the terminal shows the normal screen, the cursor and typed characters. The stack trace of that error is printed after that. | `TuiApplicationTest` (a screen that can never be drawn ends the program, and `failure()` holds the cause); by hand with such a screen |
| A5 | 1 | An exception in a key handler, in a background result or while drawing opens the error dialog "Internal error", and the next key works. If another one comes while this dialog is on top, the program ends with exit code 1. | `TuiApplicationTest` |
| A6 | 1 | No network call, file system call or wait runs on the UI thread. `LocalFiles` (except `home`, `remember`, `resolve`), `DaemonApi`, `DaemonProbe` and `DaemonStarter` are called only inside `BackgroundTasks.run`. | `FilePickerTest` with a folder read that never returns: keys still work; review of all callers |
| A7 | 1 | Only the UI thread changes screens. Results of background work arrive as `UiTask`. | `BackgroundTasksTest`; review |
| A8 | 1 | After `Task.cancel()` neither consumer runs. | `BackgroundTasksTest` |
| A9 | 1 | `AutoRefresh` never runs two loads at the same time. The next load starts one period after the end of the last one, successful or not. | `AutoRefreshTest` with a load that is slower than the period |
| A10 | 1 | After `stop()`, `AutoRefresh` starts no load, neither by `tick` nor by `refreshNow`. | `AutoRefreshTest` |
| A11 | 2 | The commands, the output and the exit codes of `dropf` do not change. `DaemonClient` exists once in the repository. | `DaemonClientTest`, `DaemonSecretStoreFactoryTest`; by hand: the commands listed in stage 2 of the plan |
| A12 | 3 | Every setting is a `@Value` parameter of `TuiApplicationProperties` without a default. With `-Dspring.config.location` the named file replaces the one in the jar as a whole. System properties and environment variables win over the file. `dropfile.home` counts only as a system property: an environment variable `DROPFILE_HOME` has no effect. | `DropFileTuiApplicationTest` |
| A13 | 3 | `DaemonProbe.check()` returns the state from the table in section 4, never throws, and creates no file or folder. | `DaemonProbeTest` with an HTTP server of the JDK, a closed port, an empty and a missing folder, a damaged token file |
| A14 | 1 | After 20 minutes without a key or paste, ticks no longer reach the screens, so no request is sent, and the title line shows "paused, press a key". The next key works as usual and refreshing goes on. The daemon can then stop by its idle timeout. | `TuiApplicationTest` with a clock that is moved forward |
| A15 | 4 | A new daemon token is used without restarting `dropft`. | `DaemonApiTest`: the store returns another token for the second call; by hand: restart the daemon while `dropft` is open |
| A16 | 4 | Every failure of `DaemonClient` becomes a `DaemonException` with the kind and message from section 7. | `DaemonApiTest` with an HTTP server for each row of the table |
| A17 | 5 | While an operation of a section runs, its other changing actions are disabled, and moving, filtering and leaving the section work. | `TableScreenTest` |
| A18 | 5 | After an operation the rows are loaded again at once, and a load that was already running is dropped. | `TableScreenTest` |
| A19 | 5 | An operation on several rows acts on the rows that were chosen when its dialog opened, also if the table was refreshed since. | `TableScreenTest` |
| A20 | 5 | Requests with ids hold at most 1000 ids. | `DaemonApiTest` with 1001 ids: two requests, one merged result |
| A21 | 3 | The daemon that `dropft` started keeps running after `dropft` ends, after its terminal is closed, and after Ctrl+C in `dropft`. | by hand on Windows and Linux |
| A22 | 1 | Every text that is drawn and is not a constant passes through `DisplayText.clean`. No ESC, no other control character and no bidirectional control reaches the buffer. | `DisplayTextTest`; hostile names in `DataTableTest`, `ConfirmDialogTest`, `FilePickerTest`, `TuiApplicationTest` (message line), from stage 4 `DetailsViewTest` |
| A23 | 6 | No secret appears in an exception, a message or a table; typed secrets are drawn as `*`. | `QuickShareScreenTest`, from stage 8 `ConnectFormTest`: draw the forms and search the buffer; review of all uses of the four DTOs |
| A24 | 1 | Nothing is written to standard output or standard error while the UI is open: no banner, no log line of Spring or of a library, also not one of `java.util.logging`. The same holds with a settings file that says nothing about banner and logging. | `DropFileTuiApplicationTest`: the context starts, a logger of `java.util.logging` warns, and the captured output is empty; by hand with JLine in a container without `infocmp` |
| A25 | 1 | The code follows `CLAUDE.md`: helpers are private instance methods, static only where section 5.3 names it, in the main class and for constants, static imports only of test libraries. The Toolkit is called through its class name. | review |
| A26 | 1 | Only the main class and the packages `config` and `terminal` import Spring. Every other class can be created in a test without a context. | review: search for `org.springframework` |
| A27 | 3 | Leaving `dropft` sends nothing to the daemon and ends within 5 seconds, also while a request is open. | `DropFileTuiApplicationTest`: the context is closed while an HTTP request has no answer; no class of a bean has a public method `shutdown()` or `close()` without arguments, except `BackgroundTasks` and `HttpClient`; by hand: leave `dropft`, then `dropf status` |
| A28 | 3 | If the start fails (a setting is missing or malformed, the settings file is missing, a directory is not absolute, no backend works), standard error gets exactly two lines, `dropft cannot start: <message of the innermost cause>` and `Settings: <file>`, standard output stays empty, and the exit code is 1. | `DropFileTuiApplicationTest` with a port that is not a number; by hand for the other cases |

## 11. Tests

JUnit and AssertJ come with `spring-boot-starter-test`. Mockito is not used: collaborators are small classes with overridable methods, the daemon is `com.sun.net.httpserver.HttpServer` of the JDK, the token store is `new DefaultDaemonSecretStore(new RuntimeKeyValueStore<>())`.

**With a Spring context: only `DropFileTuiApplicationTest`.** It checks what Spring does: the objects fit together, nothing is printed, the sources of the settings, the two lines of a failed start, and closing. It starts the context with `new SpringApplicationBuilder(DropFileTuiApplication.class).bannerMode(Banner.Mode.OFF).run(arguments)` and closes it itself, because each case has its own arguments; so it is not a `@SpringBootTest`. What `main` does is tested through `DropFileTuiApplication.start(...)`: the JVM of Surefire has no terminal, so without arguments it ends with the message of A2. `OutputCaptureExtension` of Spring Boot captures the output. No terminal is needed, because creating the context does not open one.

**Without Spring: everything else.** The harness `TestUi` (stage 1, test sources, package `app`, because it uses package-private methods of `TuiApplication`; public for the tests of the other packages) runs the whole UI on the thread of the test. It does the steps of `ToolkitRunner` with the router and the focus of the Toolkit, so keys take the same way as in a terminal:

```java
private final FocusManager focusManager = new FocusManager();
private final EventRouter router = new EventRouter(focusManager, new ElementRegistry());
private final DefaultRenderContext context = new DefaultRenderContext(focusManager, router);
// constructor: focus.use(focusManager); tasks.connect(results::add); router.addGlobalHandler(application::handle); application.open(); draw();

private void send(Event event) {
    if (router.route(event).isHandled()) {
        draw();
    }
}

private void draw() {
    Buffer buffer = Buffer.empty(new Rect(0, 0, width, height));
    Frame frame = Frame.forTesting(buffer);
    focusManager.clearFocusables();
    router.clear();                                     // keeps the global handler
    Element root = application.element();
    root.render(frame, frame.area(), context);
    context.registerElement(root, frame.area());
    List<String> order = focusManager.focusOrder();
    if (!order.isEmpty() && !order.contains(focusManager.focusedId())) {
        focusManager.setFocus(order.getFirst());
    }
    // picture = buffer.get(x, y).symbol() of every cell, one line per row, without spaces at the end
}
```

| Method | What it does |
|---|---|
| `TestUi(Clock clock)`, `TestUi(Clock clock, Function<UiContext, Screen> menu)` | the first screen is empty, or the given one |
| `size(width, height)` | another size of the window; 80x24 at first |
| `open(screen)` | pushes a screen and calls `settle()` |
| `press(KeyCode)`, `ctrl(char)`, `type(String)`, `paste(String)` | one key, one combination with Ctrl, one key per character, one `PasteEvent` |
| `tick()` | one tick |
| `settle()` | one tick, then every result of the background threads, until none came for 120 ms (400 ms for the first) |
| `picture()`, `focus()`, `quitting()`, `ui()` | the text on the screen, the id that has the focus, whether the program would end, the `UiContext` |
| `unfinished(name)` | adds a name to the unfinished work |

- Only the two cases of A4 and A5 need the real event loop: `TuiApplicationTest` runs `TuiApplication.run` with a `ToolkitRunner` over a `TestBackend` on a thread of its own.
- Time comes from a `Clock` or from the argument of `tick`, never from `Instant.now()`.
- The release images run the tests as root in Alpine, and Windows creates links only with a privilege. A test that needs an unreadable folder or a link checks this first with a JUnit assumption (`build-and-launch.md`, section 4).
- `dropfile-client` is tested without Spring too.

## 12. Limits that stay

- The TUI trusts whatever listens on the daemon port of the loopback address, exactly like the CLI. On a shared machine another user can take the port while the daemon is down and receive the token. This is `AUDIT.md` 5.1 and `BACKLOG.md` item 6; the fix belongs into `DaemonClient` and then covers both clients.
- The files in `conf/` are read with the rights of the user who runs `dropft`; their protection is described in the root `README.md`, "Machines shared with other users".
- On Linux Java reads file names in the encoding of the locale. With `LANG=C` a name with other than ASCII characters probably cannot be opened, neither by the picker nor by the daemon. **Not checked**, stage 1.

## 13. Open questions

They are collected in [README.md](README.md), section 5, with the default that applies until the maintainer decides.

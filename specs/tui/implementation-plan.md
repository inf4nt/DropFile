# Spec: TUI implementation plan

Status: in progress (2026-12-31, revised 2027-01-01). Implemented through stage: 11 of 12.

Twelve stages, in this order. Each one builds, passes its tests and can be tried by hand. What to build is written in [architecture.md](architecture.md), [components.md](components.md), [commands.md](commands.md) and [build-and-launch.md](build-and-launch.md); this file says when, and how to know that it is done.

`daemon/` is `dropfile-daemon/src/main/java/com/evolution/dropfiledaemon/`.

| Stage | Result | Requirements | Draft |
|---|---|---|---|
| 1 | Prototype on a real terminal: a table that refreshes itself, and the file picker | 79 | 2000 |
| 2 | `dropfile-client`; the CLI uses it | 2 | 300 |
| 3 | Settings, state of the daemon, menu, `daemon start` | 15 | 450 |
| 4 | Calls to the daemon, sections that refresh, `daemon` | 13 | 350 |
| 5 | `connections share`: the first section with a table, forms, results | 30 | 550 |
| 6 | `quickshare`: passwords, QR code | 16 | 200 |
| 7 | `connections access` | 4 | - |
| 8 | `connections trusted-out`, `current`, `connect` | 7 | 200 |
| 9 | `connections browse`, `connections download` | 7 | - |
| 10 | `connections trusted-in`, `discovery`, `traffic` | 4 | - |
| 11 | Launchers, archives, install scripts, Docker, documents | 7 | - |
| 12 | Check of the whole | 1 | - |

"Requirements" counts the rows whose first stage number is this one. "Draft" is the size of the throw-away implementation in lines of Java without tests and empty lines, rounded, where one was written.

## 1. Rules for every stage

1. Read `CLAUDE.md`, [README.md](README.md) and the sections that the stage names.
2. Write down the commit before the stage. `/verify-spec` and `/verify-tests` need it as their base.
3. Create what has the number of the stage in the tables of the specifications, and nothing of a later stage. The one exception is `Shortcut`, which gets all its values in stage 1.
4. Write the tests of the stage (section 3) together with the code. A test is in the module and the package of its class.
5. If a specification is wrong or cannot be done, do not deviate from it silently. Correct a class, a signature or a text in the specification in the same change. Ask the maintainer first if the behavior that a user sees would change.
6. "Accepted by" names a requirement in the step that fulfils it. If its check also names a test class of a later step or stage, that part is added there.
7. The stage is finished when
   - `mvn clean verify` in the root passes;
   - every requirement of the stage has its test, or its check by hand has a line in section 16;
   - the documents are changed (`build-and-launch.md`, section 11);
   - the status line of all six files names the stage;
   - `/verify-tests` and `/verify-spec` have no open finding ([README.md](README.md), section 3, says how to call them and what to expect).
8. Commit only when the maintainer asks for it.

## 2. Trying it by hand

Two peers on one machine need two daemons. Build the jars first with `mvn -DskipTests package` in the root. On Linux and macOS, each line in its own terminal:

```sh
DROPFILE_DEV_INSTANCE=a DROPFILE_DEV_PORT=18182 ./development/dev-daemon.sh
DROPFILE_DEV_INSTANCE=b DROPFILE_DEV_PORT=18183 ./development/dev-daemon.sh
DROPFILE_DEV_INSTANCE=a DROPFILE_DEV_PORT=18182 ./development/dev-tui.sh
DROPFILE_DEV_INSTANCE=b DROPFILE_DEV_PORT=18183 ./development/dev-cli.sh status
```

On Windows in PowerShell, for example the TUI of the first one:

```powershell
$env:DROPFILE_DEV_INSTANCE = "a"; $env:DROPFILE_DEV_PORT = "18182"; .\development\dev-tui.cmd
```

- **Wait 10 seconds after the start of a daemon before another one connects to it.** Until then it refuses every handshake (`daemon/service/ReplyAttackGuard.java:64`, `:146-148`), and the access key of the attempt is used up nevertheless (`daemon/handshake/HandshakeFacade.java:67`). The TUI shows this as "failed with status code 404".
- The development scripts do not set `dropfile.home`, so `dropft` cannot start the daemon there. To try that before stage 11, unpack a portable archive (`release/release.portable.sh`) and name its folder with an absolute path:

  ```sh
  HOME_DIR=/path/to/dropfile
  java "-Ddropfile.home=$HOME_DIR" "-Ddropfile.daemon.daemon-secrets.directory=$HOME_DIR/conf" "-Ddropfile.daemon.installation-seed.directory=$HOME_DIR/conf" -jar dropfile-tui/target/dropfile-tui-1.40.0.jar
  ```

  In PowerShell:

  ```powershell
  $d = "C:\path\to\dropfile"
  java "-Ddropfile.home=$d" "-Ddropfile.daemon.daemon-secrets.directory=$d\conf" "-Ddropfile.daemon.installation-seed.directory=$d\conf" -jar dropfile-tui\target\dropfile-tui-1.40.0.jar
  ```

- To see a narrow screen, make the terminal 40 columns wide and 12 lines high. Every new screen is looked at in this size, at 80x24 and at the full size.

## 3. Tests

| Stage | Module | Test classes |
|---|---|---|
| 1 | `dropfile-tui` | `DropFileTuiApplicationTest`, `TerminalStarterTest`, `TuiApplicationTest`, `BackgroundTasksTest`, `AutoRefreshTest`, `MessageLineTest`, `ShortcutTest`, `DataTableTest`, `ConfirmDialogTest`, `ChoiceDialogTest`, `ErrorDialogTest`, `LocalFilesTest`, `FilePickerTest`, `DisplayTextTest`, `TimesTest` |
| 2 | `dropfile-client` | `DaemonClientTest`, `DaemonSecretStoreFactoryTest` |
| 3 | `dropfile-client` | `DaemonProbeTest`, `DaemonStarterTest` |
| 3 | `dropfile-tui` | `MenuScreenTest`, `DaemonStartScreenTest`, and the cases about settings and closing in `DropFileTuiApplicationTest` |
| 4 | `dropfile-tui` | `DaemonApiTest`, `LiveScreenTest`, `DetailsViewTest`, `DaemonScreenTest` |
| 5 | `dropfile-tui` | `TableScreenTest`, `ResultDialogTest`, `DisplaySizeTest`, `ShareScreenTest`, `FormDialogTest`, `ShareAddsTest`, and K9 in `TuiApplicationTest` |
| 6 | `dropfile-tui` | `QrCodeTest`, `QuickShareScreenTest`, and the new parts of `FormDialogTest` and `DetailsViewTest` |
| 7 | `dropfile-tui` | `AccessScreenTest` |
| 8 | `dropfile-tui` | `TrustedOutScreenTest`, `CurrentScreenTest`, `ConnectFormTest` |
| 9 | `dropfile-tui` | `BrowseScreenTest`, `DownloadScreenTest` |
| 10 | `dropfile-tui` | `TrustedInScreenTest`, `DiscoveryScreenTest`, `TrafficScreenTest` |

How to write them, and which one has a Spring context, is in `architecture.md`, section 11. Two helpers in the test sources of `dropfile-tui` save repetition:

- `TestUi` (stage 1, package `com.evolution.dropfiletui.app`): the whole UI without a terminal, described there. A test compares whole lines of its `picture()` with the mock-ups of the specifications.
- `FakeDaemon` (stage 4, package `com.evolution.dropfiletui.daemon`): the `HttpServer` of the JDK on a free port of `127.0.0.1`. A test sets status and body per path, waits for a request, and reads method, path, headers and body of what was received. It gives a `DaemonClient` whose token store is in memory.

The test of a section (`ShareScreenTest` and so on) covers at least: the header and one row at 40x12 and at 80x24; the default order; the order of a column that is not sorted as text; the filter; the text without rows; the details; every key of the section with the request that reaches `FakeDaemon`; each question with its title and default answer; and that nothing is sent after No.

## 4. Stage 1: prototype

Goal: find out how TamboUI behaves in real terminals before the rest is written. Four steps; each one builds and can be a commit of its own.

**Step 1.1: module, terminal, frame.** Read `architecture.md`, sections 2, 5, 6, 7, 9 and 11; `components.md`, sections 1 to 3 and 6; `build-and-launch.md`, sections 2, 3, 4, 7 and 8.

1. The module: root `pom.xml`, `dropfile-tui/pom.xml`, `logback.xml`, the `COPY` line for its `pom.xml` in the four release Dockerfiles.
2. `DropFileTuiApplication` with arguments, context and exit codes; `DropFileTuiConfiguration` with the beans of stage 1; the package `terminal`.
3. The packages `text` and `app` without `AutoRefresh`; in `component` everything of stage 1 except `Column`, `DataTable` and `TableActions`; `TestUi`.
4. A first screen for trying things, in the package `screen`. It is not described in the specifications and has no name there, because stage 5 deletes it. It is called "the prototype" here. Its title is `prototype`, and it is the first screen until stage 3. Its actions have no key (`Shortcut.NONE`) and are run from the list of actions: each dialog of stage 1 with long names, a message, one action that throws (A5), and one after which every drawing of this screen throws, also the one behind a dialog (A4). The next steps add more.
5. `development/dev-tui.sh`, `development/dev-tui.cmd`, `development/README.md`, `CLAUDE.md`.

Accepted by: A1, A2, A3, A4, A5, A7, A8, A14, A22, A24, A25, A26; K1, K2, K3, K5, K6, K7, K8, K10, K11, K12, K13, K14, K15, K16; D1, D2, D3, D4, D5, D8; B1, B2, B3, B4, B5, B6, B16.

**Step 1.2: table with refresh.** Read `components.md`, section 4.

1. `AutoRefresh`, `Column`, `DataTable`, `TableActions`.
2. The prototype becomes a table of 200 generated rows: id, name, size, time. Among the names: one of 120 characters, one in Japanese, one in Chinese, one with an emoji, one with ESC and one with U+202E. Every second a background load that sleeps 300 ms brings new data in which sizes changed, one row is gone and one is new.
3. Ctrl+D asks with `ConfirmDialog` and removes the chosen rows from the generated data, Ctrl+X removes all, Ctrl+R refreshes.

Accepted by: A9, A10; K4; T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11, T12, T13, T14, T15.

**Step 1.3: file picker.** Read `components.md`, section 5.

1. `FileEntry`, `LocalFiles`, `FilePicker`.
2. In the prototype Ctrl+N opens the picker for files and folders, and an action without a key opens the one for files only. The chosen path appears as a message.

Accepted by: A6; P1, P2, P3, P4, P5, P6, P7, P8, P9, P10, P11, P12, P13, P14, P15, P16, P17, P18, P19, P20, P21.

**Step 1.4: real terminals.** Do this list in every environment of the table in `architecture.md`, section 9.5, that says "not checked", with both backends (`TAMBOUI_BACKEND=panama`, then `jline3`). Points 1, 2, 5 and 8 can already be tried after step 1.1, and that is worth it: a problem there changes everything after it. The implementer asks the maintainer for environments that only they have.

| # | Do | Expected |
|---|---|---|
| 1 | start `dropft` | the screen appears, no line of the JVM, of Spring or of another library on it |
| 2 | press all keys of `components.md`, section 3, and the arrows, PgUp, PgDn, Home, End; run an action from the list that Ctrl+G opens | each does what is written there; Esc works at once, not only with the next key |
| 3 | paste a Japanese name into the filter and a path into the path field of the picker; where an input method is installed, also type Japanese | the text is there once and complete |
| 4 | look at the rows with Japanese, Chinese and the emoji | the columns after the name are aligned; a row with an emoji may be one column off, the rows below it may not |
| 5 | make the window wider, narrower, smaller than 40x12, large again | drawn again within a second, no remains of the old picture |
| 6 | let it refresh for 10 minutes | no flicker, no remains, less than 3 % of one CPU |
| 7 | select text with the mouse and copy it | works |
| 8 | leave with Ctrl+Q, with Ctrl+C, with Esc and with the action after which drawing fails | the old content of the terminal is back, typed characters and the cursor are visible; in the last case the stack trace follows |
| 9 | close the window while `dropft` runs | its Java process ends |
| 10 | on Linux: start with `LANG=C` and open a folder that holds a Japanese name | it starts; write down what the picker shows and whether the file can be chosen (`architecture.md`, section 12) |

**Decision.** Write the results into `architecture.md`, section 9.5, and into section 16 here, and show them to the maintainer.

| Result | Then |
|---|---|
| Everything works with at least one backend in Windows Terminal and in a desktop terminal of Linux | go on with stage 2 |
| A backend starts somewhere but misbehaves, the other one is fine | The fallback of A3 does not notice this. Write it down; in stage 11 the launcher of that platform sets `TAMBOUI_BACKEND`. Go on. |
| A key does not arrive in some environment | Add the environment to the table "What arrives" in `components.md`, section 3, and go on: the action is in the list of actions too. Ask the maintainer only if neither Ctrl+Q nor Ctrl+C arrives. |
| Neither backend works in one of the two terminals of the first row | **Stop and ask the maintainer.** The choices: a fix in TamboUI, dropping that terminal, or another library. The last one changes the packages `terminal`, `app`, `component`, `file` and `screen`; texts, requests, table rules and the other modules stay. |

**Termux is not a condition here**: the maintainer has checked it with a large TamboUI prototype. New for it are only the keys of `components.md`, section 3, and the folder `~/storage` (P21). Try both when a phone is at hand, at the latest in stage 11. Copy the jar to the phone and run it with the Java that `release/portable/installer/termux/full-install.sh` installs; Esc, Tab, Ctrl and the arrows are in the extra row of the keyboard. Write down the time until the first screen as well: open question 6 in [README.md](README.md) needs it.

## 5. Stage 2: `dropfile-client`

Goal: one client for both programs. Nobody who uses `dropf` notices anything. Read `architecture.md`, sections 2.1 and 4; `build-and-launch.md`, sections 2, 4, 9 and 11.

1. Run the commands of the table below with the code before the stage and keep their output.
2. The module, its place in the root `pom.xml`, the four release Dockerfiles, `docker/Dockerfile`.
3. Move `DaemonClient` with `git mv`, so that its history stays. Add `DaemonClientSettings` and `DaemonSecretStoreFactory`.
4. The CLI: `dropfile-cli/pom.xml`, `DropFileCliConfiguration`, two imports.
5. `CLAUDE.md`; the line numbers of `DaemonClient.java` in `AUDIT.md`, then `/verify-audit`. The old path of `DaemonClient.java` in the specifications: `architecture.md`, section 1, `commands.md`, section 2, and `build-and-launch.md`, section 1, cite it; search `specs/` for others.
6. Run the commands again and compare.

Accepted by: A11, B7; B1, B4 and B16 again.

Tests. `DaemonClientTest`, with an `HttpServer`: the token is read from the store for every request and sent as `Bearer`; path, method and body of one call of each kind (GET, POST with and without a body, DELETE with and without a body); `X-Timeout-Ms` only when a timeout is given; 400 and 404 are answers, not exceptions; a closed port, a missing token and a timeout give the exceptions of `architecture.md`, section 7, with the messages of today. `DaemonSecretStoreFactoryTest`: a token that was saved is read by a second store for the same folders; an empty folder and a missing one give an empty result and stay as they are.

By hand, with `development/dev-cli` on Windows or Linux. Ids and times differ, everything else has to be the same, including the exit code:

| Situation | Commands |
|---|---|
| the daemon runs | `status --list`; `connections share add README.md -y`; `connections share ls --list`; `connections share rm <id> -y`; `connections access generate`; `connections access ls --list`; `connections access rm-all -y`; `quickshare add README.md`; `quickshare ls --list`; `quickshare rm-all -y`; `connections trusted-out --list`; `connections download ls --list`; `connections ping` (fails: no peer) |
| the daemon runs, but `DROPFILE_DEV_INSTANCE` names another instance | `status` (fails: no token, or 404) |
| the daemon is stopped | `status`; `connections share ls --stacktrace` |

## 6. Stage 3: settings, menu, `daemon start`

Goal: `dropft` knows its daemon and can start it. Read `architecture.md`, sections 2.8, 2.9, 4, 5.3 ("Start and settings") and 5.4; `commands.md`, sections 4 and 5; `build-and-launch.md`, sections 6 and 7.

1. `dropfile-tui/pom.xml`: the dependencies of stage 3. `application.properties`, `TuiApplicationProperties`.
2. In `dropfile-client`: `DaemonState`, `DaemonStatus`, `DaemonProbe`, `DaemonStarter`.
3. `DaemonException`, `Failures`, `DaemonStartScreen`, `MenuScreen`. The menu is the first screen now and has two entries, `daemon start` and `prototype`.
4. `DropFileTuiConfiguration`: the beans of stage 3 (`architecture.md`, section 5.4).
5. `CLAUDE.md` for this stage.

Accepted by: A12, A13, A21, A27, A28; C13, C14, C15, C16, C17, C18, C19, C20, C21; B8; B6 for the messages about settings; B16 again.

Tests: `DaemonStarterTest` starts a script in a temporary folder that takes the place of `bin/dropfd`, and checks the exception when there is none. `DaemonStartScreenTest` uses a probe and a starter whose answers the test sets.

By hand, with an unpacked archive (section 2), on Windows and on Linux:

- start the daemon with Enter on `[ Start ]`; after the message "The daemon is running" leave `dropft` and see with `dropf status` that the daemon still runs; the same after closing the terminal of an open `dropft`, and after Ctrl+C;
- start with a port that another program uses (`-Ddropfile.daemon.port=...`), with a settings file without a key (`-Dspring.config.location=file:...`), and with `conf/.installation.json` renamed: the texts are those of `commands.md`, section 5, and of `build-and-launch.md`, section 7. Rename the file back.

## 7. Stage 4: calls to the daemon, `daemon`

Goal: a section that refreshes itself and survives everything a daemon can do. Read `architecture.md`, sections 5.3 ("Daemon calls", "Sections"), 6 and 7; `commands.md`, sections 3 and 6; `components.md`, section 8.

1. `DaemonApi` with the methods of stage 4 and the mapping of failures.
2. `LiveScreen`, `InfoScreen`, `DetailsView` with values, `DaemonScreen`; its entry in the menu.

Accepted by: A15, A16; V1, V2, V7; C1, C2, C3, C4, C5, C22, C23, C24; T14 for a load that fails later.

By hand: open `daemon`; run cache-reset, gc and shutdown from the list of actions; see `daemon start` appear; start the daemon again with the development script and see the section go on by itself, which also shows that the new token is read. Then stop the daemon while a dialog is open.

## 8. Stage 5: `connections share`

Goal: the pattern that all other sections repeat. Two steps. Read `commands.md`, sections 2, 3 and 7; `components.md`, sections 6 to 8.

**Step 5.1: rows.** `TableScreen`, `DetailsScreen`, `ResultDialog`, `DisplaySize`, `ShareScreen` with details, `rm` and `rm-all`; the methods of `DaemonApi`; the menu entry. Delete the prototype and its menu entry.

Accepted by: A17, A18, A19, A20; T16; V3, V4; D6, D7; C6, C7, C8, C9, C10, C11, C12, C25.

**Step 5.2: adding.** `FormDialog` with text fields, `ShareAdds`; `add` in `ShareScreen`; `QuitDialog` and the question when leaving (K9).

Accepted by: F1, F2, F3, F4, F7, F12; K9; C26, C27, C28, C29, C30, C31.

By hand: share three files, one of them of several gigabytes, one with a Japanese name; meanwhile open other sections, add another file, press Ctrl+Q and answer No, then press Ctrl+C twice and see `dropft` end. Remove one file on the disk and see "broken". Remove a row with `dropf connections share rm` while its question is open in `dropft`, then answer Yes: the result says "not found". Compare table, details and results with `dropf connections share ls --list`.

## 9. Stage 6: `quickshare`

Read `commands.md`, section 8; `components.md`, sections 7 and 8; `architecture.md`, section 8.

1. `dropfile-tui/pom.xml`: zxing. `QrCode`, `Cycle`; `Picture` and `Note` in `DetailsView`; yes/no fields, masked and hidden fields, `showBusy` and `showReady` in `FormDialog`.
2. `QuickShareScreen`, the methods of `DaemonApi`, the menu entry.

Accepted by: A23; F5, F6, F8, F9, F10, F11; V5, V6, V8; C32, C33, C34, C35, C36, C37.

By hand: scan the code with a phone in the same network, in a dark and in a light terminal; open the archive with the shown password, a generated one and a typed one with a space at its end; see "used" after the download; the details at 40x12; a file and a folder.

## 10. Stage 7: `connections access`

Read `commands.md`, section 9.

`AccessScreen`, the methods of `DaemonApi`, the menu entry.

Accepted by: C38, C39, C40, C41.

By hand: generate a key in the TUI of instance `a`, connect from instance `b` with `dropf connections connect http://127.0.0.1:18182 --secret` and that key; the open details say "No longer in the list".

## 11. Stage 8: `connections trusted-out`, `current`, `connect`

Read `commands.md`, sections 10 and 11; `components.md`, section 7. Two steps.

**Step 8.1.** `TrustedPeer`, the methods of `DaemonApi`, `TrustedOutScreen` and `CurrentScreen` with ping, reconnect and disconnect; the menu entries. Accepted by: C42, C45, C46, C47, C48.

**Step 8.2.** The choice in `FormDialog`, `ConnectForm`. Accepted by: C43, C44; F5 for the choice; A23 for the access key.

By hand, with the two daemons of section 2: connect with a key; connect again to the same peer at `http://localhost:18183` as "peer ..." and see one row with ` +1`; a wrong key; a closed port; ping while the peer is stopped; disconnect one of two peers; reconnect the one that is not current and see it become current.

## 12. Stage 9: `connections browse`, `connections download`

Read `commands.md`, sections 12 and 13.

`BrowseScreen`, `DownloadScreen`, the methods of `DaemonApi`, the menu entries.

Accepted by: C49, C50, C51, C52, C53, C54, C55.

By hand: download a file of several gigabytes and see progress and speed; kill it; get three files at once, one of them already running; stop the peer during a download and in `browse`; compare with `dropf connections download ls --list`.

## 13. Stage 10: `connections trusted-in`, `discovery`, `traffic`

Read `commands.md`, sections 14 to 16.

`TrustedInScreen`, `DiscoveryScreen` with `connect`, `TrafficScreen`, the methods of `DaemonApi`, the menu entries. The menu is complete now.

Accepted by: C56, C57, C58, C59.

By hand: revoke a peer and see the other side lose its connection; traffic during a download. Discovery: two machines in one network that trust each other. Two daemons on one machine should also find each other, because the listener shares its port (`daemon/multicast/MulticastListener.java:106`); this was not tried.

## 14. Stage 11: launchers, releases, documents

Read `build-and-launch.md` as a whole. Four steps.

1. The four launchers. Try them in an unpacked archive: put `dropfile-tui.jar`, its settings file and the launcher into `jars/tui`, `conf` and `bin` by hand. If stage 1 found a platform that needs a certain backend, its launcher sets `TAMBOUI_BACKEND`.
2. The four release Dockerfiles, the license texts, the two install scripts.
3. `docker/Dockerfile` and the wrapper.
4. The documents of `build-and-launch.md`, section 11, for this stage.

Accepted by: B9, B10, B11, B12, B13, B14, B15; B4 and B16 again; A2, A21 and A28 once more with the launchers.

By hand, on Windows and on Linux with the real archives: unpack another build over the folder and see its version with `dropft --version`; an installation folder without write permission; the keys, `~/storage` and the time until the menu in Termux, if that was not done in stage 1. `dropf` and `dropfd` of the same archive work as before.

## 15. Stage 12: check of the whole

1. Walk through section 2 of `commands.md` with `dropf --help` and the help of every group (C60).
2. Do the list of step 1.4 again with the finished program, from the real launchers, in all environments that are available. Then complete `README.md` in the root ("Tested on") with what was really tested.
3. Take everything out of the specifications that only described the way: the entry `prototype`, files that were moved, the notes about the throw-away project, "stage" in texts where it no longer helps. Correct or remove the line numbers of commit `12abe471`. The specifications then describe the program as it is.
4. `/verify-spec` for all six files with the commit before stage 1 as the base. Now there are no expected findings. `/verify-tests` for the two modules.
5. The status line of all six files: "implemented".

Accepted by: C60, and every other requirement once more.

## 16. Run results

One line for every check by hand: what, when, where, result. A requirement whose check says "by hand" counts as fulfilled only with a line here. What was tried before the implementation is in `architecture.md`, section 9.5.

| Stage | Requirement or check | Date | Environment | Result |
|---|---|---|---|---|
| 1 | A2, B6: `--version`, `--help`, wrong arguments, redirected input | 2027-01-01 | Docker, no tmux | messages and exit codes as in section 7 of `build-and-launch.md` |
| 1 | B3: AOT classes, manifest, no Lombok or picocli in the jar | 2027-01-01 | Docker | as required |
| 1 | Table of 200 rows that refreshes: cursor, marks, filter with a pasted Japanese text, confirm dialog | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, 40x12 and 40x20, panama and jline3 | worked |
| 1 | File picker: open, go up, path field with Tab completion, marks, choose | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, 40x12, jline3 | worked |
| 1 | A4, A5: an action that throws, drawing that always throws | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, 40x12, panama | the error dialog, then the next key works; exit code 1 and the stack trace for the second error |
| 1 | K5: 39x12 and back | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux | message, then the screen as before |
| 1 | Quit with Ctrl+Q, Ctrl+C, Esc | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, jline3 and panama | exit code 0 |
| 2 | A11, B7: the commands of stage 2 with `dropf` before and after the move | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), one daemon | same output and exit codes; only ids, random values and the class names in a stack trace differ |
| 3 | C15, C17, C18: the screen opens by itself, Enter on `[ Start ]` starts the daemon, `The daemon is running` | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, 40x12 and 80x24 | worked |
| 3 | The daemon stays after Ctrl+Q, Ctrl+C and after the terminal of an open `dropft` is closed | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux | worked; the first try failed on the closed terminal, fixed with the ignored hang-up signal |
| 3 | Another program on the port; `.installation.json` renamed and back; a setting without a key | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, 40x12, 40x20, 80x24 | worked; a cached missing seed was found and fixed. Not tried on Windows |
| 4 | C22, C23, V1, V2: the values of `daemon`, scrolling, the list of actions, cache-reset, gc, shutdown with its question | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, 40x12 and 80x24 | worked |
| 4 | C4, C24, A15: after shutdown `daemon start` opens; after an external restart the section goes on with the new token; daemon stopped while a dialog is open | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, 40x12 | worked |
| 5 | C25, T16, V3: the table of `connections share`, states `ok` and `broken`, details; 40x12 and 80x24 | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, 40x12 | worked |
| 5 | C6, C7, C9, C10, D6, D7: rm of one row and of two marked rows, rm-all, the result dialog | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, 40x12 | worked; the rows of the result dialog were not drawn at first, fixed |
| 5 | C26, C28, C29, F1, F2, F7: picker, form with a wrong timeout, question, adding; status line | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, 40x12 | worked |
| 5 | K9: Esc on the menu and Ctrl+C while a file is hashed: question, No, quit key twice | 2027-01-01 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, 40x12 | worked |
| 5 | Not tried by hand: a row removed with `dropf` while its question is open; comparison with `dropf connections share ls --list` (left for the final walk) | - | - | - |
| 6 | C32-C36: table, form, details of the new link, next link, 'used' after a download with `wget`, rm; 40x12, 40x40, 80x24 | 2027-01-02 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama | worked |
| 6 | V8: at 40x12 the note with the sizes is shown instead of the code (31x16); at 40x40 the whole code is shown; the drawn code is decoded back in `QrCodeTest` | 2027-01-02 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama | worked |
| 6 | C37, scanning with a phone, dark and light terminals; opening the archive with the password | - | - | not tried |
| 7 | C38-C40: table, Ctrl+N with details, QR code of the command (35x18, fits 40x40, not 40x20) | 2027-01-02 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, 40x12, 40x20, 40x40 | worked |
| 8 | C42, C45-C48: current and trusted-out without and with a peer, a second address as 'peer ...' gives one row with +1, ping, reconnect, disconnect with its question; compared with `dropf connections trusted-out --list`; 40x12 and 80x24 | 2027-01-02 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, two daemons | worked |
| 8 | C43, C44: connect with a key made by `dropf` on the other daemon; wrong key, closed port, ping of a stopped peer | 2027-01-02 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, two daemons | worked; the ends of long messages were cut off at 40 columns, now the middle is cut |
| 8 | Reconnect of a peer that is not the current one (needs two peers) | - | - | not tried |
| 9 | C49-C51: browse without a peer, three files of the peer, details, get of one file through the form, get of all marked with one failure ('File already exists') | 2027-01-02 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, two daemons, 40x12 and 80x24 | worked |
| 9 | C53-C55: download table and details, status choice, kill, kill-all; the three files have the SHA-256 of their sources; `dropf connections download ls --list` shows the same; kill and kill-all removed the completed files | 2027-01-02 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, two daemons, 40x12 and 80x24 | worked |
| 9 | C52 (peer goes offline while browse is open) and the progress of a running download | - | - | not tried |
| 10 | C56: trusted-in table, details, revoke; the list of `dropf connections trusted-in` is empty after it | 2027-01-02 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, two daemons, 40x12 and 80x24 | worked |
| 10 | C59: traffic while a 900 MB file is downloaded, details | 2027-01-02 | Docker (Alpine, Amazon Corretto 25.0.2), tmux, panama, two daemons, 40x12 and 80x24 | worked |
| 10 | C57, C58 with a real announcement: the daemon in the container joins no multicast group, `dropf connections discovery ls` is empty too; only the empty section was seen | - | - | not tried (tests only) |
| 11 | B4, B9, B15: the portable archive is built; it holds both launchers, the jar and the settings file; the license texts are in the jar | 2027-01-02 | Docker: portable release image, unpacked and run under tmux (Alpine, Corretto 25.0.2) | worked |
| 11 | B10, B11, B13: launcher through the link of `nano-install.sh` from a folder with spaces, parentheses and Japanese letters; JVM options and the DROPFILE_TUI_* variables; arguments and exit codes; Start of the daemon; `--version` from a read-only folder | 2027-01-02 | Docker: portable release image, unpacked and run under tmux (Alpine, Corretto 25.0.2) | worked |
| 11 | B12, B14, the Windows launcher, the linux, macos and windows archives, `docker/Dockerfile`, Termux | - | - | not tried |

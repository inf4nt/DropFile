# Spec: DropFile desktop, architecture

Status: planned (2026-12-31). Implemented through stage: 0 of 9. Requirements, files and names of a later stage are not in the repository yet.

Processes, modules, interfaces, IPC, the daemon lifecycle and the security rules of the desktop application. Screens are in [`ui.md`](ui.md), the mapping
of the CLI commands in [`commands.md`](commands.md), packaging in [`build-and-release.md`](build-and-release.md), the order of work in
[`implementation-plan.md`](implementation-plan.md). Start with [`README.md`](README.md): it explains the stage tags `[S1]`…`[S9]`, the marks **[P]**, **[D]**, **[?]**
and how to verify a stage.

## Context

DropFile today is a daemon (an HTTP server) and a command line client, `dropf`. The desktop application puts both, together with a Java runtime, into one installable
package with a window. The user installs nothing else, and the application starts the daemon and looks after it.

What the existing code dictates (paths and lines are in "Where it is in the code" at the end):

- **F1.** `/api/*` answers only a loopback address with a valid Bearer token. Everything else gets `404` with an empty body: a wrong token, a wrong address, an unknown path
  under `/api`, and every request before the daemon has finished its startup phases. A `404` alone therefore does not say what is wrong.
- **F2.** The daemon creates a new token on every start and writes it encrypted to `.daemon.bin`. This happens in the last startup phase, after the web server has bound the port.
  Until then the file still holds the token of the previous run.
- **F3.** The file is encrypted with ChaCha20-Poly1305. The key is derived from the seed in `.installation.json`.
- **F4.** The daemon has no CORS configuration.
- **F5.** The launchers of the archives keep `conf/`, `logs/` and `downloads/` in the program folder and pass `-Dspring.config.location`, which replaces the defaults inside the jar.
- **F6.** Every valid `/api` request counts as activity. The daemon stops itself after 30 minutes without activity, measured with the wall clock and checked every 5 minutes.
- **F7.** `POST /api/daemon/shutdown` answers at once. The process exits with code 0 about 2 seconds later, or up to 10 seconds more when downloads have to be stopped. A stopped download cannot be resumed.
- **F8.** The log goes to the folder in the system property `logging.path`, or to `./logs` of the working directory. The environment-variable spelling that Spring accepts for other
  properties has no effect here, because `logback-spring.xml` looks the name up literally **[P]**.
- **F9.** An error of a request with a valid token is `400` with the message as plain text.

## Decisions

### D1. How the application gets the token

| Option | For | Against |
|---|---|---|
| **The main process reads `.installation.json` and `.daemon.bin` and decrypts them** | Works for a daemon started by the application and for one started by `dropf`. No Java change, no extra process | The derivation exists twice, in Java and in TypeScript |
| A Java helper prints the token | One implementation | 1.5 to 2 s per call, and a program that prints the token is a new way to lose it |
| The application creates the token and hands it to the daemon | No decryption | The daemon has to change, and the application could not use a daemon started by `dropf` |
| Every operation runs the bundled `dropf` | No token handling at all | About 2 s per command **[P]**, output parsing, no live refresh |

**Chosen: the first.** The duplicated derivation is about 15 lines. An integration test runs it against the real daemon jar, so a change of `CryptoFileOperations` breaks a test
instead of the users. `createDecipheriv` does not know ChaCha20-Poly1305 in Electron 45, because Electron uses BoringSSL ("Unknown cipher"); Web Crypto does **[P]**.
Node calls that part of Web Crypto "Active development" **[D]**, so the unit tests run inside Electron, not in plain Node (see `build-and-release.md`).

### D2. Which process talks to the daemon

| Option | For | Against |
|---|---|---|
| **Main** | The token stays in one process; the page needs no network access at all | Every operation needs an IPC channel |
| Renderer | No IPC for data | The daemon would need CORS (F4), the token would live in the page, and the Content Security Policy would have to allow connections |

**Chosen: main.** The IPC channels are the narrow list the security requirements ask for anyway.

### D3. Where the data lives

| Option | For | Against |
|---|---|---|
| Program folder, as in the archives | One folder, easy to copy | Not writable in `Program Files` or `/opt`, and an update or uninstallation deletes it |
| **A folder per user, outside the program** | Always writable, survives updates, separate for every user of the machine | A second place to know about |

**Chosen: a folder per user** (A50). It keeps the layout of an archive installation (`conf/`, `logs/`), so the README sections on `conf/` stay valid. The daemon sets no permissions on it,
and neither does the application: `%LOCALAPPDATA%` and the usual home directory already keep other users out, and `CLAUDE.md` rules out permission code.

### D4. How the daemon gets its configuration

| Option | For | Against |
|---|---|---|
| A full copy of `application.properties` in `conf/`, as in the archives | Same as the archives | The copy survives an update of the program. A key added later is missing in it, and the daemon does not start |
| **The defaults inside the jar plus a small file with the differences** | An update brings its own defaults; the file holds only what this user changed | Differs from the archives |

**Chosen: the second.** The application does not pass `spring.config.location`. It passes the file as an additional location, and the values in it win **[P]**.

### D5. Closing the window and quitting

A daemon that stops with the window would interrupt downloads and break the links and keys that were just handed out. A daemon that always stays would surprise a user who closed the program.
**Chosen:** the first time the window is closed, the application asks and offers to remember the answer (A72). "Quit" always ends the daemon that the application started, and asks first when
something would be lost (A73).

### D6. Idle shutdown

**Chosen: unchanged.** The health check of the application is a valid `/api` request, so the daemon never becomes idle while the application runs (F6). If the application disappears without
stopping the daemon, the daemon ends itself 30 to 35 minutes after its last activity.

### D7. Another DropFile, or a busy port

| Option | For | Against |
|---|---|---|
| Use the next free port silently | No question | The peers know the old address; the firewall and a tunnel know the old port |
| Take over the installation that is there | One identity | The application cannot know where an unpacked archive lives, and two programs would write to the same `conf/` |
| **Say so and offer "Try again" and "Use another port…"** | Nothing changes behind the user's back | One question |

**Chosen: the last.** An archive installation keeps its own data. `README.md` of the project explains how to move it by hand (`build-and-release.md`, B60).

### D8. A daemon that is already running on the same data

`dropf daemon start` of the bundled CLI, or an earlier crash of the application on Linux, leaves a daemon that uses the same `conf/`. **Chosen:** the application uses it ("attached") and does not
stop it on quit. Starting a second daemon on the same files is never done.

Attaching has the limitation the CLI has today (`README.md` of the project, "Machines shared with other users"): a process of another user that listens on the port while the daemon is stopped can answer as if it were the daemon.
A daemon that the application starts itself does not have it, because of the rule in A61. The fix is planned for the daemon and the CLI together (`BACKLOG.md`, item 6), and A40 keeps the
place where the application would change small.

### D9. How the page is loaded

**Chosen:** a custom scheme, `dropfile://app/`, served from the application archive. The page has a real origin, IPC can check it, and the response carries the Content Security Policy as a header.
Pages from `file://` have no usable origin and need extra privileges that the fuses switch off.

### D10. Libraries in the page

**Chosen:** React and a QR encoder (`uqr`, no dependencies). No component library, no table library, no state library. The table needs its own model anyway: marks that survive refresh and filter, a removal
dialog that counts hidden rows. Its windowing is about 30 lines and handles 10,000 rows (36 rows in the DOM, about 3 ms per scroll step **[P]**).

## Requirements

The last column names the test file under `desktop/test/`, or the manual check `M…` in `implementation-plan.md`.

### Boundaries

| # | Stage | Requirement | Check |
|---|---|---|---|
| A1 | S1 | Only the main process opens connections to the daemon, reads the token and touches files. The preload script only forwards calls. The page gets everything through the interface `Backend`. | `unit/imports.test.ts` |
| A2 | S1 | No file in `src/renderer` or `src/shared` imports `electron`, a `node:` module, or anything from `src/main` or `src/preload`. No file in `src/shared` uses React. | `unit/imports.test.ts` |
| A3 | S1 | Only `src/renderer/electron-backend.ts` reads `window.dropfile`. All other renderer files take the `Backend` from `useBackend()`. A web version replaces this one file. | `unit/imports.test.ts` |
| A4 | S1 | In `src/`, `main/daemon-client.ts` is the only file that imports `node:http`, and `main/port-probe.ts` the only one that imports `node:net`. No file there imports `node:https` or calls `fetch`. | `unit/imports.test.ts` |
| A5 | S1 | In `src/`, `main/daemon-process.ts` is the only file that imports `node:child_process`. | `unit/imports.test.ts` |

### Window and page security

| # | Stage | Requirement | Check |
|---|---|---|---|
| A10 | S1 | The window is created with `sandbox: true`, `contextIsolation: true`, `nodeIntegration: false`, `webviewTag: false`, `spellcheck: false`, `devTools: !app.isPackaged`, and `app.enableSandbox()` is called before `ready`. | `e2e/security.test.ts` |
| A11 | S1 | If the switch `--no-sandbox` is present, the application prints and shows "DropFile does not run without the Chromium sandbox. Start it without --no-sandbox." and exits with code 1 before it creates a window or starts the daemon. The switch is read **before** `app.enableSandbox()`, which removes it **[P]**. | `e2e/security.test.ts`: it starts the process itself, reads the text from the error output, and on Windows ends the process, because the message box waits for a click |
| A12 | S1 | The page comes from the scheme `dropfile`, registered as `standard` and `secure` before `ready`. The handler is registered in the session of A17, because a scheme belongs to one session **[D]**, and reads the files from `out/renderer` under `app.getAppPath()`. It answers only `GET` for the host `app` and paths that match `^/[A-Za-z0-9_./-]*$`, contain no `..` and end in `.html`, `.js`, `.css`, `.svg` or `.png` (`/` means `/index.html`). Everything else is `404`. | `unit/app-protocol.test.ts` |
| A13 | S1 | Every response of the scheme has the headers `Content-Security-Policy` with exactly the value in "Content Security Policy" below, `X-Content-Type-Options: nosniff` and `Cache-Control: no-store`. | `unit/app-protocol.test.ts`, `e2e/security.test.ts` |
| A14 | S1 | In the page, all of these fail: an inline script, `eval`, assigning a string to `innerHTML`, `fetch` to the daemon and to `https://example.com`, an image from another host. | `e2e/security.test.ts` |
| A15 | S1 | Navigation to any address, `window.open`, `target="_blank"` and `<webview>` do nothing. No source file calls `shell.openExternal`. | `e2e/security.test.ts`, `unit/imports.test.ts` |
| A16 | S1 | All permission requests and permission checks of the page are refused. | `e2e/security.test.ts` |
| A17 | S1 | The page runs in the in-memory session `session.fromPartition('dropfile-ui', { cache: false })`. What the page writes to `localStorage` is gone after a restart, and `isPersistent()` is `false` **[P]**. | `e2e/security.test.ts` |
| A18 | S1 | The application menu is removed (`Menu.setApplicationMenu(null)`), so the packaged application has no shortcut for developer tools or reload. | `e2e/security.test.ts` |
| A19 | S2 | When the page process ends unexpectedly, the window reloads the page once. A second time within 60 seconds shows a native error box with "Reload" and "Quit". The daemon keeps running in both cases. | `e2e/start.test.ts` |

### IPC

| # | Stage | Requirement | Check |
|---|---|---|---|
| A20 | S1 | There is one channel per operation, exactly those in "IPC channels" below, and one event channel, `dropfile:event`. `src/shared/channels.ts` is the only place with their names. A test compares the registered handlers with the list. | `unit/channels.test.ts` |
| A21 | S1 | No channel accepts a URL, an HTTP method, a path of the daemon's API, a file system path or a command. Files are named by a selection id (A30), entries by the id the daemon gave them. | `unit/channels.test.ts` (argument decoders), review |
| A22 | S1 | Every handler decodes its argument with a decoder from `src/main/decode.ts` before it does anything else: type, length, allowed values, and no unknown fields. A wrong argument gives an `AppError` of the kind `invalid`, and nothing is sent to the daemon. | `unit/operations.test.ts` |
| A23 | S1 | A handler refuses a call unless `event.senderFrame` is the main frame of the application window (the same object as `webContents.mainFrame` **[P]**) and its origin is `dropfile://app`. `ipc.ts` asks the function `isOwnPage` in `operations.ts`, so that a test needs no window. | `unit/operations.test.ts` |
| A24 | S1 | Handlers never reject. They return `Result<T>`, because Electron passes on only the message of a rejected promise **[D]**. | `unit/operations.test.ts` |
| A25 | S1 | The preload script exposes one object, `window.dropfile`, with one function per operation and `subscribe`. It exposes neither `ipcRenderer` nor a function that takes a channel name. | `e2e/security.test.ts` |
| A26 | S1 | Limits of the decoders: an id has 1 to 128 characters, no white space and no control characters; a list of ids has 1 to 10,000 entries; an address 1 to 2,048 characters; an alias, a file name and a password 1 to 256; an access key 1 to 64; a text for the clipboard 1 to 65,536. | `unit/operations.test.ts` |
| A27 | S4 | `desktop.copyText` writes one `ClipboardItem` with `clipboard.write`. With `secret: true` it has on Windows also the format `electron application/osclipboard;format="ExcludeClipboardContentFromMonitorProcessing"` with one byte. Windows then keeps the text out of the clipboard history and does not send it to other devices **[D]**; that Electron writes this format so that Windows honours it is **[?]** (M4.2). | `unit/operations.test.ts`, M4.2 |

### Files chosen by the user

| # | Stage | Requirement | Check |
|---|---|---|---|
| A30 | S5 | Only the main process knows which paths the user chose. `files.choose` opens the system dialog, `files.fromDrop` takes dropped files. Both return `SelectedPath` with an id. The operations that share something take this id, so the page cannot name a path that the user did not choose. | `unit/selections.test.ts`, `unit/operations.test.ts` |
| A31 | S5 | The path of a dropped file comes from `webUtils.getPathForFile` in the preload script. A `File` made by a script has the path `''` **[P]** and is rejected. | `e2e/share.test.ts` |
| A32 | S5 | The path is made absolute and normalized, as `dropf` does, and shown in this form. Links are not resolved. `stat` decides between `file` and `folder`; anything else is rejected with "Not a file or a folder". A path that cannot be read is rejected with the reason. | `unit/selections.test.ts` |
| A33 | S5 | The registry keeps at most 500 selections and drops the oldest. An unknown id gives "This file is no longer selected. Choose it again." | `unit/selections.test.ts` |
| A34 | S6 | "Show in folder" takes the operation id of a download. The main process reads the path from the daemon's answer and calls `shell.showItemInFolder`. The application never opens or runs a downloaded file. | `unit/operations.test.ts`, `unit/imports.test.ts` (`shell.openPath` only in `src/main/operations.ts` with the three fixed folders) |

### Daemon client

| # | Stage | Requirement | Check |
|---|---|---|---|
| A40 | S1 | All HTTP goes through `DaemonClient.call`. Endpoints are the constants in `src/main/daemon-endpoints.ts`. The host is always `127.0.0.1`, the port is the one in the settings. | `unit/daemon-client.test.ts` |
| A41 | S1 | Every request has `Authorization: Bearer <token>`. A body is JSON with `Content-Type: application/json`. Connections are not kept alive, so a restart of the daemon leaves no dead connection behind. | `unit/daemon-client.test.ts` |
| A42 | S1 | Timeouts: the health check `ping` 5 s, everything else 70 s as in `dropf`. `share add` has its own rule (C40). | `unit/daemon-client.test.ts` |
| A43 | S1 | `200` is the only success. A body longer than 64 MiB ends the request with an error. The JSON is decoded with the decoders of `src/main/decode.ts`; unknown fields are ignored, a missing or wrong one is an error of the kind `internal` that names the field. | `unit/daemon-client.test.ts`, `unit/decode.test.ts` |
| A44 | S1 | The token is kept in memory. After a `404` the client reads the files again. If the token changed, it repeats the request once. If not, the error is `unavailable` with "The daemon is starting, or another program answers on port N". | `unit/daemon-client.test.ts` |
| A45 | S1 | Other errors: connection refused → `unavailable`, "The daemon is not running"; timeout → `timeout`, "The daemon did not answer within N seconds"; `400` and any other status → `daemon` with the body as the message, or "The daemon refused the request" when it is empty. `details` holds method, path, status, duration and body. It never holds a header. | `unit/daemon-client.test.ts` |
| A46 | S1 | The derivation in "Reading the token" gives the token of a running daemon, and that of a folder written by the tests. | `unit/token-reader.test.ts`, `integration/real-daemon.test.ts` |
| A47 | S9 | Every endpoint of the table in `commands.md` is called against the real daemon, and its answer passes the decoder. | `integration/real-daemon.test.ts` |

### Data folder and settings

| # | Stage | Requirement | Check |
|---|---|---|---|
| A50 | S1 | The data folder is `%LOCALAPPDATA%\DropFile` on Windows and `$XDG_DATA_HOME/dropfile` on Linux, or `~/.local/share/dropfile` when `XDG_DATA_HOME` is unset, empty or not absolute. `DROPFILE_DESKTOP_DATA_DIRECTORY`, when set to an absolute path, replaces it. | `unit/paths.test.ts` |
| A51 | S1 | The data folder holds `conf/`, `logs/` and `ui/`. `ui/` is the `userData` folder of Electron and is set before anything else uses it. | `unit/paths.test.ts`, `e2e/start.test.ts` |
| A52 | S1 | Nothing is written to the program folder while the application, the daemon or the bundled `dropf` runs. | M1.4, `scripts/packaged-smoke.mjs` |
| A53 | S1 | The folders of `.daemon.bin` and `.installation.json` are `conf/` of the data folder, unless `DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY` or `DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY` is set in the environment, as for the launchers. The application passes both to the daemon. | `unit/paths.test.ts` |
| A54 | S1 | The port of the daemon is `server.port` in `conf/dropfile-daemon.application.properties`, and 18181 when the file or the key is missing. A value that is not a number from 1 to 65535 gives the failure `configuration`, which names the file. The file is read as Java reads it: comments, the separators `=`, `:` and white space, continued lines, escapes, and the last value of a repeated key wins. | `unit/properties-file.test.ts`, `unit/settings.test.ts` |
| A55 | S2 | The application writes only `server.port` and `dropfile.daemon.downloads.directory` in this file and `dropfile.daemon.port` in `conf/dropfile-cli.application.properties`. Both files hold only changed keys. Every other line is kept byte for byte, and the file is replaced by writing a temporary file next to it and renaming it. `\` is written as `\\`, a character outside printable ASCII as `\uXXXX`, a leading space as `\ `. A folder whose name contains `${` is refused, because Spring would read it as a placeholder. | `unit/properties-file.test.ts`, `unit/settings.test.ts` |
| A56 | S2 | On every start the application adds `dropfile.daemon.downloads.directory` with `<Downloads folder of the user>/DropFile` if the key is missing, and sets `dropfile.daemon.port` of the CLI file to the port of the daemon if they differ. | `unit/settings.test.ts` |
| A57 | S2 | Settings of the window are in `ui/settings.json`: `closeAction`, `lastFolder`, `window`. A missing or broken file gives the defaults and is no error. No secret and nothing that a peer sent is stored in it. | `unit/settings.test.ts`; from S4 also `e2e/secrets.test.ts` |

### Daemon lifecycle

| # | Stage | Requirement | Check |
|---|---|---|---|
| A60 | S1 | Start, in this order: create the folders (A51); prepare the settings (A56, from S2); look at the port. If nobody listens, start the daemon. If somebody listens and `ping` with the current token gives `200`, attach. Otherwise repeat the check every 500 ms for 5 s (a daemon that is still starting answers `404`), then fail with `port-in-use`. If there is no `.daemon.bin`, no request is sent, only a connection is tried. | `unit/daemon-supervisor.test.ts` |
| A61 | S1 | Before it starts the daemon, the application remembers the bytes of `.daemon.bin`. After the start it sends nothing until the file has other bytes. Then it reads the token and calls `ping` every 200 ms until it gets `200`. The state is then `running` with `startedByApp: true`. The new file proves that our daemon has the port (F2), so a foreign listener never gets a token. | `unit/daemon-supervisor.test.ts`, `integration/real-daemon.test.ts` |
| A62 | S1 | The daemon is started without a shell, with the command in "Starting the daemon" below. Its working directory is the data folder. No argument and no log line holds a token or a secret. | `unit/daemon-supervisor.test.ts`, `integration/real-daemon.test.ts` |
| A63 | S1 | If the daemon is not ready 60 s after the start, it is killed and the failure is `timeout`. If it exits before that, the failure follows the table "Start failures". | `unit/daemon-supervisor.test.ts`, `unit/start-failure.test.ts` |
| A64 | S1 | The last 64 KiB of the daemon's output are kept in memory, decoded as UTF-8, and shown on the failure screen. They are not copied to the log of the application. | `unit/daemon-supervisor.test.ts` |
| A65 | S2 | While the daemon runs, `ping` is called every 5 s, the next one 5 s after the previous ended. After two timeouts in a row the state has `responsive: false`; the next `200` sets it back. A daemon that is alive but does not answer is never killed for that reason: with one busy CPU this can last minutes (`BACKLOG.md`, item 15). | `unit/daemon-supervisor.test.ts` |
| A66 | S2 | A daemon started by the application that exits unexpectedly with a code other than 0 or by a signal is started again once, and the page shows that links, access keys and sessions of the previous run are gone. A second such exit within 5 minutes gives the failure `crashed`. | `unit/daemon-supervisor.test.ts`, M2.5 |
| A67 | S2 | An unrequested exit with code 0 (`dropf daemon shutdown` in a terminal) gives `stopped` with the reason `outside`, and the daemon stays stopped. Exception: within 2 minutes after the computer woke up (`powerMonitor`, event `resume`) it is started again, because the idle check uses the wall clock and can stop the daemon right after a long sleep (F6). On waking up the application calls `ping` at once. | `unit/daemon-supervisor.test.ts`, M2.6 |
| A68 | S2 | An attached daemon for which two checks in a row fail other than by a timeout gives `stopped` with the reason `outside`. It is not started again automatically. | `unit/daemon-supervisor.test.ts` |
| A69 | S1 | Stopping the daemon: the application sends `POST /api/daemon/shutdown` and waits up to 15 s for the exit; for an attached daemon it waits until nobody listens on the port. A daemon started by the application that is still alive then is killed. The state is `stopping` and then `stopped` with the reason `user`. | `unit/daemon-supervisor.test.ts`, `integration/real-daemon.test.ts` |
| A70 | S2 | `start`, `shutdown` and `changePort` called while one of them runs do not start a second procedure: the same operation returns the running one, another one waits for it. | `unit/daemon-supervisor.test.ts` |
| A71 | S2 | Only one instance runs per data folder (`requestSingleInstanceLock` after `userData` is set). A second start shows and focuses the window of the first. If the first is quitting, it finishes and starts again: it calls `app.relaunch()` before it ends **[P]**. | `e2e/start.test.ts`, M2.4 |
| A72 | S8 | Closing the window: with `closeAction` `ask`, the question "Keep DropFile running in the background?" (`ui.md`, "Questions of the system"); with `background`, the window is hidden; with `quit`, A73. Until S8, closing the window is A73. | `e2e/close-and-quit.test.ts` |
| A73 | S2 | Before the application quits (A77), it asks if it started the daemon and there are downloads with the status `DOWNLOADING`, quickshare links that still work (`expired` is `false`, `expiredAt` is in the future) or access keys whose `expiredAt` is in the future, with the question in `ui.md`, "Questions of the system". "Cancel" leaves everything as it was. The three lists are read with a limit of 3 s, so their decoders are part of S2; if one cannot be read, the question is asked and says so. There is no question for an attached daemon, and none while the daemon is starting. | `e2e/close-and-quit.test.ts` |
| A74 | S2 | There is no question when the system asks the application to end. On Linux `SIGTERM` arrives as `before-quit`, the application can finish its work, and the exit code is 0 **[P]**. Every quit that the user asks for goes through one function in `src/main/lifecycle.ts`, which asks first and then calls `app.quit()`; a `before-quit` that did not come from it is a request of the system and leads to A77 at once. On Windows `before-quit` is not emitted when the session ends **[D]**: the daemon ends with the session, and its next start marks the downloads as `INTERRUPTED`. | `e2e/close-and-quit.test.ts` (Linux), M2.7 |
| A75 | S2 | If the main process is killed: on Windows the daemon ends with it **[P]**; on Linux it keeps running **[P]**, and the next start of the application attaches to it. | M2.8 |
| A76 | S2 | `changePort` checks that the port is free, asks as in A73 if the daemon runs and something would be lost, writes both files (A55), stops the daemon and starts it again. For an attached daemon it is refused with "Stop the daemon first". | `unit/daemon-supervisor.test.ts`, `e2e/daemon-screen.test.ts` |
| A77 | S1 | Quitting: the daemon that the application started is stopped as in A69, or killed if it is still starting; then the process ends with code 0. An attached daemon keeps running. Until S2 closing the window and `SIGTERM` do this without a question. | `e2e/start.test.ts`, `scripts/packaged-smoke.mjs` |

### Log and notifications

| # | Stage | Requirement | Check |
|---|---|---|---|
| A80 | S1 | The application writes `logs/dropfile-desktop.log`: time, level, event. Of the calls of the daemon it writes every failed one and, after each start of the daemon, the first successful one of each endpoint, with the endpoint name, status and duration; so the periodic calls do not fill the file. It never writes headers, bodies, tokens, access keys, passwords, links, paths or names of files. At 5 MiB the file is renamed to `dropfile-desktop.1.log`. | `unit/app-log.test.ts` |
| A81 | S4 | After a run that creates an access key, connects with a key and, from S7, creates a quickshare link with a password, none of these values and no token is found in `logs/dropfile-desktop.log` or in any file under `ui/`. | `e2e/secrets.test.ts` |
| A82 | S6 | `DownloadWatcher` asks for the downloads with the status `DOWNLOADING` every 2 s. When an operation it knew is no longer among them, or an operation that the application started is not among them, it reads the full list and reports `COMPLETED` or `ERROR` once. An operation that is `STOPPED` or gone is not reported; one that the application started is looked for in the next polls for 10 s before it counts as gone, because the daemon adds the entry just after it has answered. After a start of the daemon the first answer is only remembered. | `unit/download-watcher.test.ts` |
| A83 | S6 | A finished or failed download gives a system notification when the window is hidden, minimized or not focused, and a message inside the window otherwise. More than three at once give one notification with the counts. A click shows the window with this download selected. On Windows the application calls `app.setAppUserModelId` at its start with the `appId` of `electron-builder.yml`; the installer writes the same id into the Start menu entry, and by it Windows connects a notification with the application **[D]**. | `e2e/downloads.test.ts`, `unit/project.test.ts` (compares the two ids), M6.3 |
| A84 | S6 | The file name in a notification is cut to 100 characters, control characters are removed, and on Linux `&`, `<` and `>` are escaped, because the notification service there reads markup and Electron does not escape it **[D]**. | `unit/download-watcher.test.ts` |

## Processes and modules

```
 renderer (sandboxed page)          preload (sandboxed)            main (Node)
 React screens                      window.dropfile                ipc.ts → operations.ts → daemon-client.ts → HTTP 127.0.0.1:<port>
   └ useBackend(): Backend  ─────▶  one function per operation ─▶    │                          └ token-reader.ts → conf/.daemon.bin
                                    ◀──── dropfile:event ─────────   ├ daemon-supervisor.ts → daemon-process.ts → java -jar dropfile-daemon.jar
                                                                     ├ selections.ts, settings.ts, app-log.ts
                                                                     └ window.ts, tray.ts, notifications.ts, download-watcher.ts
```

Everything lives in the new top-level folder `desktop/`, an npm project of its own (why: `build-and-release.md`, "Decisions").

| File under `desktop/src/` | Responsibility | Imports `electron` |
|---|---|---|
| `shared/result.ts`, `shared/model.ts`, `shared/backend.ts`, `shared/channels.ts` | The types below and the channel names | no |
| `main/index.ts` | Creates the objects and connects them. No logic | yes |
| `main/paths.ts` | `resolvePaths`: program folder, data folder, `conf`, `logs`, `ui`, secrets, seed | no |
| `main/properties-file.ts`, `main/settings.ts` | The two `.properties` files and `ui/settings.json` | no |
| `main/token-reader.ts` | "Reading the token" | no |
| `main/daemon-endpoints.ts`, `main/daemon-client.ts`, `main/decode.ts` | HTTP to the daemon, decoders for answers and IPC arguments | no |
| `main/port-probe.ts` | `isListening(port)`: tries a TCP connection to `127.0.0.1` for 1 s | no |
| `main/java-command.ts`, `main/daemon-process.ts` | Which Java, which jar and which options; one daemon process with its output | no |
| `main/daemon-supervisor.ts`, `main/start-failure.ts` | The lifecycle of the daemon, A60 to A70 and A76; the table "Start failures" | no |
| `main/operations.ts` | One function per channel: decode, call, map | no (gets the `shell`, `dialog` and `clipboard` functions as parameters) |
| `main/ipc.ts` | Registers the operations, checks the sender, sends events | yes |
| `main/selections.ts` | `SelectionRegistry` (A30 to A33) | no |
| `main/app-protocol.ts` | `resolveAsset` and the headers (A12, A13) | no (registration is in `index.ts`) |
| `main/window.ts`, `main/lifecycle.ts` | The window (A10, A15 to A18, U1); a page that ends, closing, quitting, single instance, signals, sleep (A19, A67, A71 to A75, A77) | yes |
| `main/download-watcher.ts` | A82, A84 | no |
| `main/tray-menu.ts` | The menu and the picture for a state (U100, U101) as data | no |
| `main/notifications.ts`, `main/tray.ts` | Notifications and the tray | yes |
| `main/app-log.ts` | A80 | no |
| `preload/index.ts` | `contextBridge.exposeInMainWorld('dropfile', …)` | yes |
| `renderer/…` | The page, see `ui.md` | no |

Files that do not import `electron` get what they need through their parameters, so unit tests run them without a window.

## Interfaces

`src/shared/result.ts`

```ts
export type AppErrorKind = 'daemon' | 'unavailable' | 'timeout' | 'invalid' | 'internal';

export interface AppError {
  readonly kind: AppErrorKind;
  /** For the user. May contain text from the daemon or from a peer: show it as text only. */
  readonly message: string;
  /** "Show details", the counterpart of --stacktrace. */
  readonly details: string;
}

export type Result<T> = { readonly ok: true; readonly value: T } | { readonly ok: false; readonly error: AppError };
```

`src/shared/model.ts`: one interface per DTO of the daemon, with the same field names, so nothing is renamed on the way. Times are ISO-8601 strings, sizes and speeds are the
display strings of the daemon (`"1.25MB"`).

```ts
export interface TrustedOut { readonly remoteFp: string; readonly remoteNodeFp: string; readonly currentFp: string; readonly sessionId: string | null; readonly address: string; readonly lastSeen: string; readonly created: string; readonly system: string; readonly updated: string }
export interface TrustedIn { readonly remoteFp: string; readonly currentFp: string; readonly sessionId: string | null; readonly created: string; readonly updated: string }
export interface AccessKey { readonly id: string; readonly key: string; readonly ttlMillis: number; readonly expiredAt: string; readonly commands: readonly string[]; readonly created: string }
export interface RemoteFile { readonly id: string; readonly fingerprint: string; readonly alias: string; readonly size: string; readonly created: string }
export interface StartedDownload { readonly operationId: string; readonly fingerprint: string; readonly fileId: string; readonly filename: string }
export interface DiscoveredPeer { readonly fingerprint: string; readonly address: readonly string[]; readonly created: string }
export type DownloadStatus = 'DOWNLOADING' | 'COMPLETED' | 'STOPPED' | 'ERROR' | 'INTERRUPTED';
export interface Download { readonly operation: string; readonly fingerprint: string; readonly fileId: string; readonly file: string; readonly progress: string; readonly speed: string | null; readonly accessible: boolean; readonly status: DownloadStatus; readonly created: string; readonly updated: string }
export interface SharedFile { readonly id: string; readonly alias: string; readonly resourcePath: string; readonly resourceRealPath: string; readonly hash: string; readonly size: string; readonly accessible: boolean; readonly created: string }
export interface PeerTraffic { readonly fingerprint: string; readonly download: string; readonly upload: string; readonly totalDownload: string; readonly totalUpload: string }
export interface QuickshareLink { readonly id: string; readonly resourcePath: string; readonly resourceRealPath: string; readonly size: string; readonly secret: string | null; readonly relative: string; readonly external: string | null; readonly wireless: readonly string[]; readonly ethernet: readonly string[]; readonly directory: boolean; readonly secure: boolean; readonly singleUse: boolean; readonly expired: boolean; readonly ttlMillis: number; readonly expiredAt: string; readonly updated: string; readonly created: string }
export interface DaemonInfo { readonly systemInfo: Readonly<Record<string, string>>; readonly configuration: Readonly<Record<string, string>>; readonly interfaces: Readonly<Record<string, readonly Readonly<Record<string, string>>[]>> }
export interface BatchResult { readonly found: Readonly<Record<string, string>>; readonly notFound: readonly string[]; readonly ambiguous: Readonly<Record<string, readonly string[]>> }
```

`src/shared/backend.ts`

```ts
export interface Backend {
  readonly daemon: {
    state(): Promise<Result<DaemonState>>;
    /** Does nothing while the daemon runs. */
    start(): Promise<Result<null>>;
    /** Asks first if something would be lost (A73). Also ok when the user cancelled: the state then stays `running`. */
    shutdown(): Promise<Result<null>>;
    info(): Promise<Result<DaemonInfo>>;
    ping(): Promise<Result<PingResult>>;
    resetCache(): Promise<Result<null>>;
    collectGarbage(): Promise<Result<null>>;
    changePort(port: number): Promise<Result<null>>;
  };
  readonly connections: {
    /** null when there is no trusted-out connection. */
    current(): Promise<Result<TrustedOut | null>>;
    trustedOut(): Promise<Result<readonly TrustedOut[]>>;
    trustedIn(): Promise<Result<readonly TrustedIn[]>>;
    connect(request: ConnectRequest): Promise<Result<null>>;
    reconnect(fingerprint: string): Promise<Result<null>>;
    disconnect(target: PeerTarget): Promise<Result<null>>;
    revoke(target: PeerTarget): Promise<Result<null>>;
    ping(fingerprint: string): Promise<Result<PingResult>>;
    traffic(): Promise<Result<readonly PeerTraffic[]>>;
    discovered(): Promise<Result<readonly DiscoveredPeer[]>>;
  };
  readonly access: {
    list(): Promise<Result<readonly AccessKey[]>>;
    generate(): Promise<Result<AccessKey>>;
    show(id: string): Promise<Result<AccessKey>>;
    remove(ids: readonly string[]): Promise<Result<BatchResult>>;
    removeAll(): Promise<Result<null>>;
  };
  readonly browse: {
    /** The files of the current connection. */
    list(): Promise<Result<readonly RemoteFile[]>>;
    download(request: DownloadRequest): Promise<Result<StartedDownload>>;
  };
  readonly downloads: {
    list(query: DownloadQuery): Promise<Result<readonly Download[]>>;
    kill(ids: readonly string[]): Promise<Result<BatchResult>>;
    killAll(): Promise<Result<null>>;
    showInFolder(id: string): Promise<Result<null>>;
  };
  readonly shares: {
    list(): Promise<Result<readonly SharedFile[]>>;
    add(request: ShareRequest): Promise<Result<SharedFile>>;
    remove(ids: readonly string[]): Promise<Result<BatchResult>>;
    removeAll(): Promise<Result<null>>;
  };
  readonly quickshares: {
    list(): Promise<Result<readonly QuickshareLink[]>>;
    add(request: QuickshareRequest): Promise<Result<QuickshareLink>>;
    show(id: string): Promise<Result<QuickshareLink>>;
    remove(ids: readonly string[]): Promise<Result<BatchResult>>;
    removeAll(): Promise<Result<null>>;
  };
  readonly files: {
    /** An empty list when the user cancelled. */
    choose(request: { readonly kind: 'file' | 'folder'; readonly multiple: boolean }): Promise<Result<readonly SelectedPath[]>>;
    fromDrop(files: readonly File[]): Promise<Result<DropResult>>;
  };
  readonly desktop: {
    environment(): Promise<Result<DesktopEnvironment>>;
    settings(): Promise<Result<DesktopSettings>>;
    changeCloseAction(action: CloseAction): Promise<Result<DesktopSettings>>;
    /** Opens the folder dialog, writes the setting. null when the user cancelled. The daemon has to be restarted. */
    chooseDownloadsFolder(): Promise<Result<string | null>>;
    openFolder(folder: 'configuration' | 'logs' | 'downloads'): Promise<Result<null>>;
    copyText(request: { readonly text: string; readonly secret: boolean }): Promise<Result<null>>;
    quit(): Promise<Result<null>>;
  };
  subscribe(listener: (event: BackendEvent) => void): () => void;
}

export type ConnectRequest =
  | { readonly type: 'key'; readonly address: string; readonly accessKey: string }
  | { readonly type: 'known-peer'; readonly address: string; readonly fingerprint: string };
export type PeerTarget = { readonly type: 'peer'; readonly fingerprint: string } | { readonly type: 'all' };
export interface PingResult { readonly millis: number }
export interface DownloadRequest { readonly fingerprint: string; readonly fileId: string; readonly filename: string | null }
export interface DownloadQuery { readonly status: DownloadStatus | null; readonly limit: number }
export interface ShareRequest { readonly selectionId: string; readonly alias: string | null; readonly timeoutMillis: number | null }
export interface QuickshareRequest { readonly selectionId: string; readonly singleUse: boolean; readonly secure: boolean; readonly password: string | null }
export interface SelectedPath { readonly selectionId: string; readonly absolutePath: string; readonly kind: 'file' | 'folder'; readonly bytes: number | null }
export interface DropResult { readonly accepted: readonly SelectedPath[]; readonly rejected: readonly { readonly name: string; readonly reason: string }[] }
export type CloseAction = 'ask' | 'background' | 'quit';
export interface DesktopSettings { readonly closeAction: CloseAction }
export interface DesktopEnvironment { readonly appVersion: string; readonly dataFolder: string; readonly cliPath: string | null; readonly downloadsFolder: string; readonly addresses: readonly string[] }

export type DaemonState =
  | { readonly phase: 'starting' }
  | { readonly phase: 'running'; readonly startedByApp: boolean; readonly port: number; readonly responsive: boolean; readonly restartedAfterCrash: boolean }
  | { readonly phase: 'stopping' }
  | { readonly phase: 'stopped'; readonly reason: 'user' | 'outside' }
  | { readonly phase: 'failed'; readonly failure: StartFailure };
export type StartFailureCode = 'port-in-use' | 'data-folder' | 'java' | 'seed' | 'configuration' | 'timeout' | 'exited' | 'crashed';
export interface StartFailure { readonly code: StartFailureCode; readonly message: string; readonly output: string }

export type BackendEvent =
  | { readonly type: 'daemon-state'; readonly state: DaemonState }
  | { readonly type: 'downloads-finished'; readonly downloads: readonly { readonly operation: string; readonly file: string; readonly status: 'COMPLETED' | 'ERROR' }[] }
  | { readonly type: 'navigate'; readonly screen: ScreenId; readonly focusId: string | null; readonly dialog: 'quickshare-file' | 'quickshare-folder' | null };
export type ScreenId = 'trusted-out' | 'trusted-in' | 'access' | 'browse' | 'discovery' | 'downloads' | 'shares' | 'traffic' | 'quickshare' | 'daemon';
```

`src/shared/channels.ts`: `channels` holds the channels of the finished stages, without the prefix.

```ts
export const channels = ['daemon.state', 'shares.list'] as const;   // S1; each stage adds its own
export type ChannelName = (typeof channels)[number];
export const channelPrefix = 'dropfile:';
export const eventChannel = 'dropfile:event';
```

Main process:

```ts
// paths.ts
export interface AppPaths { readonly program: string; readonly data: string; readonly conf: string; readonly logs: string; readonly ui: string; readonly secrets: string; readonly seed: string; readonly daemonProperties: string; readonly cliProperties: string }
export function resolvePaths(input: { readonly platform: NodeJS.Platform; readonly env: NodeJS.ProcessEnv; readonly home: string; readonly program: string }): AppPaths;

// java-command.ts: packaged <program>/runtime and <program>/jars, otherwise B12; the options are B30 and B31
export interface JavaCommand { readonly executable: string; readonly arguments: readonly string[] }
export function resolveJavaCommand(input: { readonly platform: NodeJS.Platform; readonly env: NodeJS.ProcessEnv; readonly packaged: boolean; readonly program: string; readonly repository: string }): JavaCommand;

// properties-file.ts
export function readProperties(text: string): ReadonlyMap<string, string>;                                    // A54
export function changeProperties(text: string, changes: ReadonlyMap<string, string>): string;                 // A55

// settings.ts: the two .properties files and ui/settings.json
export interface WindowBounds { readonly x: number; readonly y: number; readonly width: number; readonly height: number }
export class SettingsStore {
  /** downloads: the Downloads folder of the user, from app.getPath('downloads'). */
  constructor(paths: AppPaths, downloads: string);
  port(): Promise<number>;                               // A54; rejects with the message of the failure "configuration"
  prepare(): Promise<void>;                              // A56
  changePort(port: number): Promise<void>;               // A55
  downloadsFolder(): Promise<string>;
  changeDownloadsFolder(folder: string): Promise<void>;  // A55
  closeAction(): CloseAction; changeCloseAction(action: CloseAction): Promise<void>;
  lastFolder(): string | null; changeLastFolder(folder: string): Promise<void>;
  windowBounds(): WindowBounds | null; changeWindowBounds(bounds: WindowBounds): Promise<void>;
}

// app-log.ts: "fields" holds only names, numbers and codes, never a value of A80
export class AppLog {
  constructor(folder: string, now: () => Date);
  write(level: 'info' | 'warn' | 'error', event: string, fields?: Readonly<Record<string, string | number>>): void;
}

// selections.ts
export class SelectionRegistry {
  add(path: string): Promise<{ readonly accepted: SelectedPath } | { readonly rejected: { readonly name: string; readonly reason: string } }>;
  find(selectionId: string): SelectedPath | null;
}

// download-watcher.ts
export class DownloadWatcher {
  constructor(deps: { readonly list: (query: DownloadQuery) => Promise<Result<readonly Download[]>>; readonly onFinished: (downloads: readonly Download[]) => void; readonly now: () => number });
  daemonStarted(): void;
  startedHere(operation: string): void;
  poll(): Promise<void>;                                 // called every 2 s while the daemon runs
}

// app-protocol.ts: the path of the file under out/renderer for a request, null for 404 (A12)
export function resolveAsset(method: string, url: string): string | null;

// port-probe.ts
export function isListening(port: number): Promise<boolean>;

// token-reader.ts
export class TokenReader {
  constructor(paths: Pick<AppPaths, 'secrets' | 'seed'>);
  read(): Promise<string>;
  encryptedBytes(): Promise<Buffer | null>;
}

// daemon-endpoints.ts: one constant per row of "Requests" in commands.md
export interface Endpoint { readonly name: string; readonly method: 'GET' | 'POST' | 'DELETE'; readonly path: string; readonly answer: 'json' | 'text' | 'empty' }

// daemon-client.ts: "decode" gets the parsed JSON, the text, or null for an empty answer
export interface CallOptions<T> { readonly body?: unknown; readonly decode: Decoder<T>; readonly timeoutMillis?: number; readonly headers?: Readonly<Record<string, string>> }
export class DaemonClient {
  constructor(options: { readonly port: () => number; readonly token: TokenReader; readonly log: AppLog });
  call<T>(endpoint: Endpoint, options: CallOptions<T>): Promise<Result<T>>;
  /** 'ok' only for 200 "pong". */
  ping(): Promise<'ok' | 'refused' | 'timeout' | 'other'>;
}

// daemon-process.ts
export class DaemonProcess {
  static start(command: JavaCommand, paths: AppPaths, port: number, env: NodeJS.ProcessEnv): DaemonProcess;
  readonly pid: number | undefined;
  readonly exited: Promise<{ readonly code: number | null; readonly signal: string | null; readonly error: string | null }>;
  output(): string;
  kill(): Promise<void>;   // SIGTERM, after 5 s SIGKILL; on Windows both end the process at once
}

// start-failure.ts: the row of "Start failures" for a daemon that ended or could not be started
export interface DaemonEnd { readonly code: number | null; readonly error: string | null; readonly output: string }
export function explainEnd(end: DaemonEnd, context: { readonly port: number; readonly seed: string; readonly program: string; readonly platform: NodeJS.Platform }): StartFailure;

// daemon-supervisor.ts
export class DaemonSupervisor {
  constructor(deps: { readonly client: DaemonClient; readonly token: TokenReader; readonly settings: SettingsStore; readonly startProcess: () => Promise<DaemonProcess>; readonly isListening: (port: number) => Promise<boolean>; readonly now: () => number; readonly log: AppLog });
  state(): DaemonState;
  onState(listener: (state: DaemonState) => void): () => void;
  start(): Promise<void>;
  shutdown(): Promise<void>;
  changePort(port: number): Promise<void>;
  computerWokeUp(): void;
}

// decode.ts: throws DecodeError with the path of the wrong field
export type Decoder<T> = (value: unknown, path: string) => T;

// operations.ts: the argument is what came over IPC, not decoded yet
export type Operations = Readonly<Record<ChannelName, (argument: unknown) => Promise<Result<unknown>>>>;
export function isOwnPage(sender: { readonly origin: string } | null, mainFrame: { readonly origin: string } | null): boolean;   // A23: the same object, origin dropfile://app
```

## IPC channels

Each channel is `dropfile:` followed by the name below. Each takes one argument at most and returns `Result<T>`.

| Channel | Argument | Stage |
|---|---|---|
| `daemon.state` | none | S1 |
| `daemon.start`, `daemon.shutdown`, `daemon.info`, `daemon.ping`, `daemon.resetCache`, `daemon.collectGarbage` | none | S2 |
| `daemon.changePort` | integer from 1024 to 65535 | S2 |
| `connections.trustedOut`, `connections.trustedIn`, `connections.traffic`, `connections.discovered` | none | S3 |
| `connections.current` | none | S4 |
| `connections.connect` | `ConnectRequest` | S4 |
| `connections.reconnect`, `connections.ping` | fingerprint | S4 |
| `connections.disconnect`, `connections.revoke` | `PeerTarget` | S4 |
| `access.list`, `access.generate`, `access.removeAll` | none | S4 |
| `access.show`, `access.remove` | id; list of ids | S4 |
| `shares.list` | none | S1 |
| `shares.add`, `shares.remove`, `shares.removeAll` | `ShareRequest`; list of ids; none | S5 |
| `files.choose` | `{ kind, multiple }` | S5 |
| `files.fromDrop` | list of 1 to 500 paths, filled in by the preload script from the `File` objects | S5 |
| `browse.list` | none | S6 |
| `browse.download` | `DownloadRequest` | S6 |
| `downloads.list` | `DownloadQuery`, `limit` from 0 to 2147483647 | S6 |
| `downloads.kill`, `downloads.killAll`, `downloads.showInFolder` | list of ids; none; id | S6 |
| `quickshares.list`, `quickshares.removeAll` | none | S7 |
| `quickshares.add`, `quickshares.show`, `quickshares.remove` | `QuickshareRequest`; id; list of ids | S7 |
| `desktop.environment`, `desktop.chooseDownloadsFolder`, `desktop.quit` | none | S2 |
| `desktop.settings`, `desktop.changeCloseAction` | none; `ask`, `background` or `quit` | S8 |
| `desktop.openFolder` | `configuration`, `logs` or `downloads` | S2 |
| `desktop.copyText` | `{ text, secret }` | S2 |

`files.fromDrop` is the one place where paths cross the bridge. The page passes `File` objects and gets no function that accepts a string, so it cannot invent a path. A page process that was taken over
completely could send its own message; the sandbox is the barrier against that, not this channel.

`DesktopEnvironment.cliPath` is the path of the bundled `dropf`, and `null` when the application is not packaged. `DesktopEnvironment.addresses` are the IPv4 addresses of this computer from `os.networkInterfaces()`, without loopback and link-local ones. They are used when the daemon finds none itself (D19 in `commands.md`).

`connections.current` calls `GET /api/handshake/trust/out/latest`. When the daemon answers `400`, it calls `GET /api/handshake/trust/out`: an empty list means `null`, otherwise the error is returned. The text of the error is not examined.

## Content Security Policy

One line, in this order. It works with React 19 and with Trusted Types **[P]**.

```
default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self'; connect-src 'none'; form-action 'none'; frame-ancestors 'none'; base-uri 'none'; object-src 'none'; require-trusted-types-for 'script'; trusted-types 'none'
```

Consequences for the page: no `style` attributes in the HTML file (React sets styles through the DOM, which is allowed), no inline scripts, and no `dangerouslySetInnerHTML`. A QR code is an SVG `<path>`, not an image from another place.

## Reading the token

Prototype code that works in the main process of Electron 45.8.3 against a running daemon **[P]**:

```ts
const seed = JSON.parse(await readFile(join(paths.seed, '.installation.json'), 'utf8'))._ as string;
const encrypted = await readFile(join(paths.secrets, '.daemon.bin'));
const secret = createHash('sha256')
  .update('ChaCha20-Poly1305' + 'com.evolution.dropfile.store.framework.file.CryptoFileOperations' + seed.toLowerCase(), 'utf8').digest('hex');
const rawKey = new Uint8Array(hkdfSync('sha256', Buffer.from(secret, 'utf8'), new Uint8Array(32), Buffer.from('crypto-file-operation-v1-info'), 32));
const key = await webcrypto.subtle.importKey('raw-secret' as 'raw', rawKey, 'ChaCha20-Poly1305', false, ['decrypt']);
const plain = await webcrypto.subtle.decrypt(
  { name: 'ChaCha20-Poly1305', iv: encrypted.subarray(0, 12), additionalData: Buffer.from('crypto-file-operation-v1-aad'), tagLength: 128 } as AesGcmParams,
  key, encrypted.subarray(12));
const token = JSON.parse(Buffer.from(plain).toString('utf8'))._.daemonToken as string;   // {"_":{"daemonToken":"<uuid>"}}
```

- The hexadecimal text of the hash is the key material, not its 32 bytes.
- `.daemon.bin` is a 12-byte nonce, the ciphertext and a 16-byte tag. The daemon replaces the file with an atomic move, so a reader never sees half of it.
- The two casts are there because the type definitions of TypeScript 7.1 and `@types/node` 26 do not know the algorithm yet.
- A file that is missing, or a decryption that fails, is not an error of the reader during a start (A61 keeps waiting). Outside a start it is `unavailable` with "The daemon token cannot be read" and the path of the file.

If a later Electron drops the algorithm, the unit test fails at the upgrade. The replacement would be `@noble/ciphers`, which has no dependencies.

## Starting the daemon

```
<program>/runtime/bin/java[.exe] -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError -Xmx256m -Xms64m -jar <program>/jars/daemon/dropfile-daemon.jar
```

- Working directory: the data folder. This is what puts the log into `logs/` (F8).
- No shell, `windowsHide: true`, not detached, standard input closed, standard output and error read by the application.
- Environment: that of the application, plus
  - `SERVER_PORT` with the port. It is always set, so a `SERVER_PORT` that the user has for another program does not reach the daemon;
  - `DROPFILE_DAEMON_APPLICATION_HOME_DIRECTORY` with the data folder;
  - `DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY` and `DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY` (A53);
  - `SPRING_CONFIG_ADDITIONALLOCATION` with `optional:file:<data>/conf/dropfile-daemon.application.properties`;
  - on Linux, `LC_ALL=C.UTF-8` if the first non-empty value of `LC_ALL`, `LC_CTYPE` and `LANG` does not name UTF-8. Without a UTF-8 locale Java cannot open files with other characters in their names **[P]**.
- Paths of the data folder go through the environment and not through the command line, because `java.exe` reads its arguments in the ANSI code page of Windows. A data folder with Cyrillic and Chinese characters works this way **[P]**.
- The three numbers are defaults. `DROPFILE_DAEMON_CPU_COUNT`, `DROPFILE_DAEMON_RAM_MB_XMX` and `DROPFILE_DAEMON_RAM_MB_XMS` replace them (B31). Why two processors, the serial collector and 256 MB: `build-and-release.md`, D26.

## Start failures

The first rule that matches decides. `output` is what the daemon printed.

| Code | Rule | Message |
|---|---|---|
| `data-folder` | A folder of A51 cannot be created or written | "DropFile cannot write to `<folder>`: `<reason>`" |
| `configuration` | `server.port` is not a port (A54) | "`server.port` in `<file>` is not a port number." |
| `port-in-use` | A60, or `output` contains `Port <number> was already in use` **[P]** | "Port N is used by another program. It may be another DropFile installation." |
| `java` | The process cannot be started, or `output` contains `could not find java.dll` or `Could not find Java SE Runtime Environment` **[P]** | "The bundled Java runtime does not start." On Windows, when the program folder has characters outside ASCII: "Install DropFile into a folder whose path has only Latin letters, for example for all users." |
| `seed` | `output` contains `Cannot decrypt` | "The files in `conf` cannot be decrypted. The installation seed is probably in another folder: `<seed folder>`." with a pointer to "Keeping the seed outside the folder" in `README.md` of the project |
| `timeout` | A63 | "The daemon did not start within 60 seconds" |
| `crashed` | A66 | "The daemon stopped twice within 5 minutes" |
| `exited` | Everything else | "The daemon stopped with exit code N", followed by the text of the last line of `output` that starts with `Caused by: `, if there is one |

The Java runtime cannot be started from a folder whose path has characters outside the ANSI code page of Windows **[P]**. The default folder of an installation for one user contains the user name, so this can happen; an
installation for all users avoids it.

## States

| From | Event | To |
|---|---|---|
| none | application starts | `starting` |
| `starting` | `ping` gives `200` | `running` |
| `starting` | A63, "Start failures" | `failed` |
| `running` | "Stop", quit, change of the port | `stopping` |
| `running` | unrequested exit | `starting` (A66 first time, A67 after sleep), `failed` (A66 second time), `stopped` (A67, A68) |
| `stopping` | the daemon has ended | `stopped`, or `starting` after a change of the port |
| `stopped`, `failed` | "Start", "Try again", "Use another port…" | `starting` |

Every change is sent to the page as `daemon-state`. When the state becomes `running`, every screen loads its data again.

## Security summary

- What the page can do is the list of channels. It cannot reach the network, the file system or a process.
- The token exists in the memory of the main process and in the header of its requests to `127.0.0.1`. It is not in arguments, environment variables, logs, IPC messages or files other than the one the daemon writes.
- Access keys and quickshare passwords do reach the page, because the user has to see and copy them. They are held in component state only, and they are masked until the user asks (`ui.md`).
- Text from peers (file names, aliases, addresses) is rendered as React text. It is never used as a path, an address to open, markup or a command. A file is downloaded under the name that the daemon cleaned.
- On a machine with several users: the page and the main process belong to one user, the data folder is in the profile of this user, and no secret is on a command line. The limitation of attaching is described in D8.
- The application protects nothing against root or against programs of the same user, like DropFile itself.

## Out of scope

Signing, automatic updates, starting with the session, Termux, a browser version, several daemons in one window, changing daemon settings other than the port and the downloads folder (the file is opened instead), importing an archive installation.
macOS is described in `build-and-release.md` and not tested.

## Rejected

- **A generic IPC channel that forwards any request to the daemon.** Short to write, and it would hand the whole control plane to the page.
- **Verifying who listens on the port when attaching.** Linux can show the owner of a socket, Windows needs another program for it, and `BACKLOG.md` item 6 solves it for all clients.
- **Adopting a daemon after a crash of the application**, so that quit stops it. It would need a record of the process; the idle shutdown already ends it.
- **Killing a daemon that does not answer.** It would end downloads because of a busy processor.
- **Keeping the last failed output in a file.** The daemon has its own log.

## Where it is in the code

Lines refer to commit `12abe471`. `daemon` stands for `dropfile-daemon/src/main/java/com/evolution/dropfiledaemon`, `store` for `dropfile-store/src/main/java/com/evolution/dropfile/store`, `common` for `dropfile-common/src/main/java/com/evolution/dropfile/common`, `cli` for `dropfile-cli/src/main/java/com/evolution/dropfilecli`.

| Fact | Where |
|---|---|
| F1 loopback and token check | `daemon/security/GlobalOncePerRequestFilter.java:44-59` |
| F1 `404` before the daemon is ready | `daemon/bootstrap/EndpointReadinessGuardAspect.java:35-53` |
| F2 new token on every start | `daemon/bootstrap/procedure/DaemonSecretsSingleValueStoreInitializationProcedure.java:21-24` |
| F3 labels, key derivation | `store/framework/file/CryptoFileOperations.java:25-27,98-113`; `common/crypto/CryptoTunnelChaCha20Poly1305.java:41-47,94-124`; `common/crypto/Hkdf.java:22,42-62` |
| F3 the key `_` in both files | `store/framework/single/DefaultSingleValueStore.java:10`, `store/framework/bootstrap/DefaultBootstrapStore.java:12` |
| Atomic replacement of the files | `store/framework/file/FileSystemOperations.java:70-81` |
| F4 no CORS | `daemon/security/SecurityConfig.java` has none |
| F5 launchers | `release/unix/dropfd:8-27`, `release/windows/dropfd.cmd:7-36`, `release/unix/dropf:17-18,55-65` |
| F6 activity and idle shutdown | `daemon/activity/ActivityTracker.java:52-88`, `daemon/activity/IdleShutdownMonitor.java:37-68`, `dropfile-daemon/src/main/resources/application.properties:46-47` |
| F7 exit | `daemon/DropFileDaemonApplication.java:19-28`, `daemon/download/FileDownloadOrchestrator.java:410-448` |
| F8 log folder | `dropfile-daemon/src/main/resources/logback-spring.xml:3-12` |
| F9 errors as text | `daemon/controller/GlobalControllerExceptionHandler.java:43-53` |
| Folders of the stores | `daemon/configuration/DropFileDaemonConfiguration.java:90-143`, `dropfile-daemon/src/main/resources/application.properties:15-18` |
| `Cannot decrypt` | `store/framework/file/CryptoFileOperations.java:87-94` |
| Timeouts and requests of the CLI | `dropfile-cli/src/main/resources/application.properties:5-10`, `cli/client/DaemonClient.java:204-300` |
| `dropf daemon start` | `cli/command/daemon/DaemonStartCommand.java:31-92` |

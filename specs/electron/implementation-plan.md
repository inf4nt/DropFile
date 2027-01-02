# Spec: DropFile desktop, implementation plan

Status: planned (2026-12-31). Implemented through stage: 0 of 9. Requirements, files and names of a later stage are not in the repository yet.

Nine stages in this order. After each one the application builds, its tests pass, and what it can do so far can be used. The requirements themselves are in [`architecture.md`](architecture.md) (A), [`ui.md`](ui.md) (U),
[`commands.md`](commands.md) (C) and [`build-and-release.md`](build-and-release.md) (B). This file says which of them belong to which stage, in which order to build them, and how to check the result.

## Before the first stage

| Needed | For |
|---|---|
| Windows 11 with Node.js 26, Java 25 and Maven | Development, `npm test` |
| A Linux desktop with Ubuntu 24.04 or later, real or in a virtual machine, with the same tools | `npm test` until CI does it (S2), manual checks. A container is not enough: it has no tray, no notifications and not the restriction of user namespaces that decides about the sandbox |
| Docker | The packages. Nothing else is needed for them |
| Both machines in one network | From S4: connections, downloads, links |
| A phone with a camera | S4 and S7: QR codes |

Two answers of the maintainer are needed before the first release, not before the first stage: the application id and the address in the deb (`README.md`, "Open questions").

## Rules for every stage

- **R1.** The stages are done in order. A stage may be one commit or several; the next one starts when it is complete.
- **R2.** A stage is complete when all of this is true:
  1. every requirement of its list is implemented and has the check that its table names;
  2. its acceptance criteria hold;
  3. `npm test` in `desktop/` passes on Windows and on Linux, and `mvn clean verify` still passes;
  4. its manual checks were done on both systems, and the results are in the text of the commit or pull request;
  5. the line `Status:` of all six files names the stage;
  6. `/verify-spec` has been run as described in `README.md`, "How to verify a stage".
- **R3.** Nothing of a later stage is prepared: no channel without an implementation, no empty screen, no button that does nothing. Two exceptions: `package.json` has all packages from S1 on, and `SettingsStore` has all settings of A57 from S2 on.
- **R4.** A mark **[?]** is settled in the stage that checks it. If the statement is right, the mark becomes **[P]**. If not, the spec is changed in the same commit to what is true, without a history of the change.
- **R5.** Names of files, types, functions and tests in these specs are binding, because `/verify-spec` looks for them. If another division turns out to be better, the spec is changed in the same commit.
- **R6.** Every stage adds its endpoints to `integration/real-daemon.test.ts`. Where a peer is needed, the test starts two daemons with two data folders and two ports on this computer.
- **R7.** Manual checks with an installed package use the real data folder of the user. On a computer where DropFile desktop is in daily use they are done in a virtual machine or with another user account.
- **R8.** Nothing changes in the four Maven modules. If a stage seems to need it, the stage stops and the maintainer is asked.

## Overview

| Stage | After it, the user can | Requirements |
|---|---|---|
| [S1](#s1-prototype) | Install a package and see the shared files of the daemon in it | 69 |
| [S2](#s2-lifecycle-of-the-daemon) | Rely on the daemon: start, failure, crash, another port, quitting | 35 |
| [S3](#s3-tables) | Read every list, refreshed, sorted and filtered, by mouse and keyboard | 31 |
| [S4](#s4-connections) | Connect two computers with an access key and end the connection | 31 |
| [S5](#s5-sharing-files) | Share files with peers by dialog and by drag and drop | 14 |
| [S6](#s6-browsing-and-downloading) | Browse a peer, download, get a notification | 15 |
| [S7](#s7-quickshare) | Give a file to a phone | 6 |
| [S8](#s8-tray-and-background) | Close the window and leave DropFile running | 7 |
| [S9](#s9-release) | Download published packages and read how to use them | 9 |

## S1. Prototype

**Goal.** The packaged application starts the bundled daemon, gets the token and shows a table, on Windows and on Linux. This settles the risks on which everything else rests: the packages, the Java runtime inside them, the decryption of the token
in the crypto library of Electron, the sandbox, and the rules for the page.

**Requirements:** A1–A5, A10–A18, A20–A26, A40–A46, A50–A54, A60–A64, A69, A77, A80; B1–B5, B10–B14, B20–B28, B30–B32, B40–B42, B64, B65; C1.

**The page of this stage** is a stand-in that S2 and S3 replace. From top to bottom: the state of the daemon as one line ("Starting the daemon…", "Running, port 18181", "Stopping the daemon…", "The daemon is stopped.", or the message of the failure with its output
in a `<pre>`); the button "Refresh"; an ordinary `<table>` with the columns Name, Size and Path from `shares.list`, or "Nothing is shared." The list is loaded when the state becomes `running` and with the button.

**Steps, first part: the unpackaged application**

1. The project: all files of `build-and-release.md`, "Contents of the files", except `electron-builder.yml`, `packaging/` and `release/`; `npm install` once, which writes `package-lock.json`; `npm run icons`. With an empty main script, preload script and page, `npm run typecheck` and `npm run build` pass.
   Tests: `unit/project`, `unit/imports`, `e2e/build`.
2. Folders and log: `src/shared/result.ts`, `src/shared/model.ts` (`SharedFile`), `src/main/paths.ts`, `src/main/properties-file.ts` and `src/main/settings.ts` (reading the port), `src/main/app-log.ts`. Tests: `unit/paths`, `unit/properties-file`, `unit/settings`, `unit/app-log`.
3. Talking to the daemon: `src/main/decode.ts`, `src/main/token-reader.ts`, `src/main/daemon-endpoints.ts` with `ping`, `shutdown` and `shareList`, `src/main/daemon-client.ts`; `test/support/daemon-files.ts` and `test/support/fake-daemon.ts`. Tests: `unit/decode`, `unit/token-reader`, `unit/daemon-client`.
4. Running the daemon: `src/main/java-command.ts`, `src/main/daemon-process.ts`, `src/main/port-probe.ts`, `src/main/start-failure.ts`, `src/main/daemon-supervisor.ts`; `test/support/real-daemon.ts`. Tests: `unit/java-command`, `unit/start-failure`, `unit/daemon-supervisor`, `integration/real-daemon`.
5. Window and page: `src/shared/backend.ts` and `src/shared/channels.ts` with the two channels of S1, `src/main/app-protocol.ts`, `src/main/operations.ts`, `src/main/ipc.ts`, `src/main/window.ts`, `src/main/lifecycle.ts`, `src/main/index.ts`, `src/preload/index.ts`; `src/renderer/index.html`, `main.tsx`,
   `electron-backend.ts`, `backend-context.tsx`, `App.tsx`, `styles.css`; `test/support/launch-app.ts`. Tests: `unit/app-protocol`, `unit/channels`, `unit/operations`, `e2e/security`, `e2e/start`.

Now `npm test` passes and `npm run dev` shows the shared files.

**Steps, second part: the packages**

6. `electron-builder.yml`, `packaging/`, the Dockerfile with its `.dockerignore`, the two scripts in `release/`, `.gitignore`, `scripts/packaged-smoke.mjs`.
7. Build the packages, do the manual checks, correct the sizes in `build-and-release.md`.
8. `CLAUDE.md` and `development/README.md`.

**Acceptance**

- S1.1. `npm ci` and `npm test` end with code 0 on Windows and on Linux, with the jar from `mvn package`.
- S1.2. `sh release/release.desktop.windows.x64.sh` and `sh release/release.desktop.linux.x64.sh` leave the three packages of B20 in `release/`. The host uses only Docker and a shell.
- S1.3. On Windows the installed application, started from the Start menu, shows "Running, port 18181" within 60 seconds. After `dropf connections share add <file>` with the bundled `dropf` and "Refresh", the file is in the table.
- S1.4. On Linux the same is true for the deb, and the page process is sandboxed.
- S1.5. `node desktop/scripts/packaged-smoke.mjs <executable>` ends with code 0 on both systems.
- S1.6. 20 seconds after the window was closed, no Java process of the application is left and port 18181 is free.
- S1.7. `git status` shows nothing after building, testing and packaging.

If S1.3, S1.4 or S1.5 cannot be reached, the work stops here and the maintainer is asked: all later stages rest on them.

**Manual checks:** M1.1 to M1.7.

## S2. Lifecycle of the daemon

**Goal.** The application can be used every day without a terminal: it shows why the daemon does not start, brings it back after a crash, moves to another port, runs once per user and ends without losing something silently.

**Requirements:** A19, A55–A57, A65–A68, A70, A71, A73–A76; B50; C70–C75; U1–U3, U10–U17, U55, U56, U74.

**Steps**

1. The job `desktop` in `.github/workflows/ci-cd.yml`, before anything else. It runs the tests of S1 on Ubuntu and Windows for every pull request to `main` from now on.
2. Settings: writing the two `.properties` files, `ui/settings.json` (A55 to A57).
3. `daemon-supervisor.ts`: health check, restart after a crash, stop, change of the port, one procedure at a time (A65 to A68, A70, A76).
4. `lifecycle.ts`: one instance, the question before quitting, `SIGTERM`, waking up, a page that ends (A19, A71, A73 to A75). The question needs the endpoints `downloadList`, `quickshareList` and `accessList` with their decoders.
5. The page: `Shell.tsx`, `components/Messages.tsx`, `ErrorView.tsx`, `Dialog.tsx`, `Field.tsx`, `screens/StateScreen.tsx`, `PortDialog.tsx`, `DaemonScreen.tsx`. The table of S1 moves to `screens/ShareScreen.tsx`. The navigation has two entries, Share and Daemon. With it come all channels that have the stage S2 in "IPC channels" of `architecture.md`. Endpoints: `info`, `cacheReset`, `garbageCollector`.

**Tests:** new `e2e/daemon-screen`, `e2e/close-and-quit`; more cases in `e2e/start`, `unit/daemon-supervisor`, `unit/settings`, `unit/properties-file`, `integration/real-daemon`.

**Acceptance**

- S2.1. For each code of the table "Start failures" a unit test gets the message of the table. `e2e/start.test.ts` shows `port-in-use`, `configuration`, `java` and `seed` on the screen, and after the cause is gone, "Try again" leads to `running`.
- S2.2. When the daemon process is killed, the daemon runs again within 30 seconds and the banner of U15 is shown. A second kill within 5 minutes leads to the failure `crashed` and to no further start.
- S2.3. After "Use this port" the daemon answers on the new port, both `.properties` files hold it, and the bundled `dropf daemon status` works without an option.
- S2.4. With a running download, a working link or a valid access key, quitting asks, and "Cancel" changes nothing. Without them it does not ask.
- S2.5. The job `desktop` is green on both systems.

**Manual checks:** M2.1 to M2.8.

## S3. Tables

**Goal.** Everything the daemon lists about connections and shares can be read. The table component, auto refresh, errors, the theme and the keyboard are complete, so later stages only add screens and actions.

**Requirements:** C4, C11, C12, C18, C19, C43; U4–U6, U9, U20–U30, U60–U63, U70, U110–U114.

**Steps**

1. The logic without React: `format.ts`, `table-model.ts`, `list-poller.ts`, `peers.ts`. Tests: `unit/format`, `unit/table-model`, `unit/list-poller`, `unit/peers`.
2. `components/PlainText.tsx`, `DataTable.tsx`, `DetailsPanel.tsx`, `use-list.ts`, the colours in `styles.css`. Test: `unit/theme`.
3. `screens/TrustedOutScreen.tsx`, `TrustedInScreen.tsx`, `DiscoveryScreen.tsx`, `TrafficScreen.tsx`. `ShareScreen` and the information on `DaemonScreen` change to `DataTable`. Endpoints: `trustedOut`, `trustedIn`, `traffic`, `discovered`.
4. Shortcuts and focus in `App.tsx`.

**Tests:** also new `e2e/table`, `e2e/keyboard`.

**Acceptance**

- S3.1. With 10,000 shared files from `fake-daemon.ts` the limits of U30 hold on both systems.
- S3.2. Three marked rows stay marked through a refresh that changes the order, through sorting, and through a filter that hides two of them; the line above the table says "3 marked, 2 hidden by the filter".
- S3.3. When the daemon answers `400` or nothing, the rows stay, the banner of U63 appears, and it disappears with the next good answer.
- S3.4. `e2e/keyboard.test.ts` opens every screen, sorts, filters, marks and copies without the mouse.
- S3.5. A file name with `U+202E` and one with `<img src=x onerror=…>` appear as text.

**Manual checks:** M3.1, M3.2.

## S4. Connections

**Goal.** Two computers are connected, used and disconnected without a terminal. Confirmation, results of several rows, forms and secrets work the way all later stages use them.

**Requirements:** A27, A81; C2, C3, C5, C6, C10, C13–C17, C20–C23; U7, U8, U31, U32, U40–U45, U50–U52, U71, U75.

**Steps**

1. `components/ConfirmDialog.tsx`, `ResultDialog.tsx`; `run-one-by-one.ts`, which disconnecting and revoking several rows need (D18); batches in `operations.ts` (C5, C6).
2. `ConnectionStrip.tsx`, `screens/ConnectDialog.tsx`, the buttons of Trusted out, Trusted in and Discovery. Endpoints: `latestTrustedOut`, `handshake`, `handshakeExtend`, `reconnect`, `disconnect`, `disconnectAll`, `revoke`, `revokeAll`, `tunnelPing`.
3. `components/SecretValue.tsx`, `QrCode.tsx`, `addresses.ts`, `qr-path.ts`, `screens/AccessScreen.tsx`, `AccessKeyDialog.tsx`, the secret form of `desktop.copyText`. Endpoints: `accessGenerate`, `accessShow`, `accessRemove`, `accessRemoveAll`.
4. Two daemons in `integration/real-daemon.test.ts`: key, connect, both lists, ping, reconnect, disconnect, revoke.

**Tests:** new `unit/addresses`, `unit/qr-path`, `unit/run-one-by-one`, `e2e/connections`, `e2e/access`, `e2e/confirm`, `e2e/secrets`; more cases in `unit/operations`.

**Acceptance**

- S4.1. M4.1 succeeds in both directions.
- S4.2. For Disconnect, Disconnect all, Revoke, Revoke all, Remove and Remove all, pressing Enter right after the question has opened sends nothing to the daemon.
- S4.3. A question that was opened for three rows acts on these three, although a refresh behind it adds two rows and removes one.
- S4.4. `e2e/secrets.test.ts` finds neither the access key nor the token in the log of the application or under `ui/`.

**Manual checks:** M4.1 to M4.3.

## S5. Sharing files

**Goal.** Files are shared with peers by the system dialog and by drag and drop, several at once, with a result for each.

**Requirements:** A30–A33; C40–C42, C44; U90–U95.

**Steps**

1. `src/main/selections.ts`, the channels `files.choose` and `files.fromDrop`, `webUtils.getPathForFile` in the preload script. Test: `unit/selections`.
2. `components/DropArea.tsx`, `screens/ShareDialog.tsx`, the buttons of Share. Endpoints: `shareAdd`, `shareRemove`, `shareRemoveAll`.

**Tests:** new `e2e/share`; more cases in `unit/run-one-by-one`, `unit/operations`, `integration/real-daemon`.

**Acceptance**

- S5.1. After a drop of three files and one folder on Share, the form lists the three absolute paths, and the folder under "Cannot be used". `fake-daemon.ts` has received no request to add anything before "Yes, share".
- S5.2. When the second of three files fails, the third is shared, the dialog shows all three results, and "Try the failed ones again" sends only the second.
- S5.3. While the checksum of a file of 2 GB is calculated, the window reacts, and the list shows the files that were added before it.
- S5.4. Names with spaces, Cyrillic, Chinese, `#`, `%`, `&` and `'` reach the daemon unchanged, on Linux also names with `"`.

**Manual checks:** M5.1, M5.2.

## S6. Browsing and downloading

**Goal.** The user sees the files of a peer, downloads them, follows the progress and is told when a download has ended.

**Requirements:** A34, A82–A84; C30–C33, C50–C53; U72, U105, U106.

**Steps**

1. `screens/BrowseScreen.tsx`, `DownloadDialog.tsx`. Endpoints: `browseList`, `browseGet`.
2. `screens/DownloadsScreen.tsx`, "Show in folder". Endpoints: `downloadKill`, `downloadKillAll`.
3. `src/main/download-watcher.ts`, `src/main/notifications.ts`, the application id for Windows. Test: `unit/download-watcher`.

**Tests:** new `e2e/browse`, `e2e/downloads`; more cases in `unit/operations`, `unit/project`, `integration/real-daemon` (a download between two daemons).

**Acceptance**

- S6.1. A file downloaded in M6.1 has the checksum that the other side shows for it.
- S6.2. When the current connection changes after the list was loaded, "Download…" sends no `browseGet`, and the message of C32 appears.
- S6.3. Every download that ends is reported exactly once, also one that ends within 2 seconds after its start.
- S6.4. `unit/imports.test.ts` finds `shell.openPath` only for the three folders of A34.

**Manual checks:** M6.1 to M6.3.

## S7. Quickshare

**Goal.** A file or a folder gets a link that a phone can open by its QR code.

**Requirements:** C60–C64; U73.

**Steps**

1. `screens/QuickshareScreen.tsx`, `QuickshareDialog.tsx`, `LinkDialog.tsx`, the addresses of C63 in `addresses.ts`. Endpoints: `quickshareAdd`, `quickshareShow`, `quickshareRemove`, `quickshareRemoveAll`.
2. Dropping on Quickshare, and "Create quickshare links for the folders…" in `ShareDialog.tsx`.

**Tests:** new `e2e/quickshare`; more cases in `e2e/secrets` (the password), `e2e/share`, `unit/addresses`, `unit/operations`, `integration/real-daemon`.

**Acceptance**

- S7.1. M7.1 succeeds for a file and for a folder.
- S7.2. For a used and for an expired link the dialog shows neither the link nor a QR code.
- S7.3. When the answer of the daemon has no address, the addresses of this computer are offered with the note of D19.
- S7.4. The password is found neither in the log of the application nor under `ui/`.

**Manual checks:** M7.1.

## S8. Tray and background

**Goal.** The window can be closed while downloads, links and connections go on.

**Requirements:** A72; U96, U100–U104.

**Steps**

1. `src/main/tray-menu.ts`, `src/main/tray.ts`. Test: `unit/tray-menu`.
2. The question at closing, hiding the window, "When the window is closed" on the screen Daemon, the channels `desktop.settings` and `desktop.changeCloseAction`.
3. `screens/DropDialog.tsx`; the overlay of `DropArea.tsx` on all screens.

**Tests:** new `e2e/drop`; more cases in `e2e/close-and-quit`, `e2e/daemon-screen`.

**Acceptance**

- S8.1. Each of the three values of `closeAction` does what A72 says, after a restart of the application too, and can be changed on the screen Daemon.
- S8.2. With the window hidden, nothing is requested for the lists (U61), a peer can download, and an own finished download gives a notification.
- S8.3. A drop of files and folders on Downloads sends nothing before the user has chosen in the dialog and confirmed the form after it.

**Manual checks:** M8.1, M8.2.

## S9. Release

**Goal.** CI publishes the packages, and `README.md` is enough to install and use them.

**Before it starts:** the maintainer has decided on the application id and on the address in the deb.

**Requirements:** A47; B29, B51, B52, B60–B63; C7.

**Steps**

1. The rest of `integration/real-daemon.test.ts`: all 37 endpoints.
2. The jobs `release` and `desktop-installer`.
3. `README.md` of the project.
4. The manual checks with the published packages.
5. `/verify-spec` for all files of `specs/electron/`.

**Tests:** more cases in `integration/real-daemon` (A47, C7) and `unit/project` (B29).

**Acceptance**

- S9.1. A push to `main` publishes the three packages in the `nightly` release next to the archives.
- S9.2. The smoke test passes in CI for the installed deb and for the installed `.exe`.
- S9.3. Someone who has only `README.md` can do M9.1 to M9.4.
- S9.4. `/verify-spec` gives PASS for every file of `specs/electron/`.

**Manual checks:** M9.1 to M9.4.

## Manual checks

The ids in brackets are the requirements that a check belongs to. "Expected" is what has to be seen. `<program>` is the program folder, `<data>` the data folder (`build-and-release.md`, "What is installed where"). Where nothing else is said, a check is done on Windows and on Linux.

### S1

**M1.1. Installer for one user** (B14, B20, B23). Windows 11, an account without administrator rights.
1. Start `dropfile-desktop-windows-x64.exe`. SmartScreen: "More info", "Run anyway". Choose "Only for me", leave the folder. *Expected:* no question for an administrator, the program in `%LOCALAPPDATA%\Programs\DropFile`, "DropFile" in the Start menu.
2. Start it from the Start menu. *Expected:* S1.3.
3. Write down whether the Windows firewall asks about `java.exe`, and test from the other computer with `Test-NetConnection <address> -Port 18181` what each answer leads to. The result goes into the text of B61.
4. `node desktop/scripts/packaged-smoke.mjs "$env:LOCALAPPDATA\Programs\DropFile\DropFile.exe"`. *Expected:* code 0.

**M1.2. deb** (B14, B24). Ubuntu 24.04 or later, a desktop session.
1. `sudo apt install ./dropfile-desktop-linux-x64.deb`. *Expected:* no error; `command -v dropf` prints `/usr/bin/dropf`; `sudo aa-status` lists `dropfile-desktop`.
2. Start it from the menu. *Expected:* S1.4, and the window has the icon of DropFile in the dock.
3. `node desktop/scripts/packaged-smoke.mjs /opt/DropFile/dropfile-desktop`. *Expected:* code 0.

**M1.3. tar.gz** (B20, B25). The same Ubuntu, and one distribution that does not restrict user namespaces, for example Debian. Unpack it in the home directory and start `dropfile-desktop`. *Expected:* on Debian the application starts. On Ubuntu it ends with a message about `chrome-sandbox`; after the two commands of B61 it starts.

**M1.4. Program folder** (A52). Write down names, sizes and times of all files of `<program>` before the first start (`Get-ChildItem -Recurse -File | Select-Object FullName, Length, LastWriteTimeUtc`, `find /opt/DropFile -type f -printf '%p %s %T@\n' | sort`). Use the application for some minutes, add a file with the bundled `dropf`, quit, compare. *Expected:* no difference.

**M1.5. Installer for all users** (B23). Windows. Choose "Anyone who uses this computer". *Expected:* a question for an administrator, the program in `%ProgramFiles%\DropFile`. Started by a user without administrator rights it works, and the data is in the `%LOCALAPPDATA%\DropFile` of this user. M1.4 holds here too.

**M1.6. Update and removal** (B26). Share a file. Build a package with a higher `version` in `desktop/package.json` (not committed) and install it over the first one while the application runs. *Expected:* on Windows the installer asks to close DropFile; after the start the file is still in the table. Remove the application (Windows: Settings, Apps; Linux: `sudo apt remove dropfile-desktop`). *Expected:* `<program>` is gone, `<data>` is complete.

**M1.7. Fuses** (B22). In `desktop/`: `npx electron-fuses read --app "<executable>"`. *Expected:* the values of `electron-builder.yml`. The command does not know the newest fuse, `wasmTrapHandlers`, and prints it as `undefined`; it stays enabled.

### S2

**M2.1. Busy port** (A60, U17). Start a script daemon on the port of the application (`DROPFILE_DEV_PORT=18181`, `development/README.md`), then the application. *Expected:* after about 5 seconds the failure "Port 18181 is used by another program…". "Use another port…" offers 18182; after "Use this port" the state is "Running, port 18182", and the bundled `dropf daemon status --list` shows this port.

**M2.2. Seed in another folder** (A53). Quit. In a terminal set `DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY` to a new empty folder and start the application from there. *Expected:* the failure `seed` with this folder in its text. Started without the variable, the application runs with its old data.

**M2.3. Downloads folder** (A55, A56). On the screen Daemon change the downloads folder to one with a space and a Cyrillic letter in its name, then "Restart now". *Expected:* the information table shows the folder under `daemonDownloadsDirectory`, and "Open" opens it in the file manager.

**M2.4. One instance** (A71). Start the application a second time, with its window minimized and with it behind another window. *Expected:* the window comes to the front. On Linux under Wayland the system may refuse that and only mark the window; write down what happens.

**M2.5. Crash of the daemon** (A66). End the Java process of the application (Windows: Task Manager; Linux: `kill -9`), and again within 5 minutes. *Expected:* S2.2. "Try again" then starts the daemon.

**M2.6. Sleep** (A67). Let the computer sleep for at least 40 minutes with the application open. *Expected:* within 30 seconds after waking up the state is "Running", without a failure screen.

**M2.7. End of the session** (A74). With the application open: Windows, sign out; Linux, `kill -TERM` for the main process, then once more with a logout from the desktop. *Expected:* nothing asks or holds up the logout. After `kill -TERM` the port is free within 20 seconds. The next start works, and connections and shares are still there.

**M2.8. Main process killed** (A75). Windows, `taskkill /F /PID <pid>` for the main process. *Expected:* its Java process is gone 2 seconds later. Linux, `kill -9`. *Expected:* the daemon still runs; the next start of the application shows "Running outside, port 18181", and "Stop…" stops it.

### S3

**M3.1. Theme** (U112). Change the system from light to dark and back while the application runs (Windows: Settings, Personalization, Colours; Ubuntu: Settings, Appearance). *Expected:* all colours follow at once, no text is unreadable.

**M3.2. No meaning by colour alone** (U113). Look at every screen without colours (Windows: Settings, Accessibility, Colour filters, Grayscale; Linux: a screenshot made grey). *Expected:* states, marks and errors can still be told apart.

### S4

**M4.1. Two computers** (C13–C17, C20). One with Windows, one with Linux, then with the roles exchanged. On the first: Access keys, "Generate". On the second: "Connect…" with one of the shown addresses and the key. *Expected:* the strip of the second shows the first; the first lists the second in Trusted in; the key has disappeared from its list. On the second: "Ping"; stop and start the daemon of the first;
"Reconnect"; "Disconnect…". Connect again with a new key, then "Revoke…" on the first. *Expected:* "Ping" on the second now shows an error.

**M4.2. Clipboard** (A27). Windows with the clipboard history switched on (Win+V). "Copy" next to a fingerprint, then "Copy" next to an access key. *Expected:* both can be pasted into an editor; the history has the fingerprint and not the key. Linux: both can be pasted.

**M4.3. QR code** (U75). Scan the QR code of an access key with a phone, in the light and in the dark theme. *Expected:* the text is the command shown next to the code.

### S5

**M5.1. System dialog** (U90). "Add files…", two files at once. Open the dialog again. Close it with "Cancel". *Expected:* the form lists both files; the second time the dialog starts in the same folder; "Cancel" changes nothing.

**M5.2. Real drag and drop** (U91). Drag two files and a folder from Explorer or from the file manager to Share, among them names with a space, a Cyrillic letter, `#` and `%`. Drag a file to Trusted out. *Expected:* the overlay appears while dragging, the paths are right, no file opens in the window, and Trusted out does not react (from S8: the dialog of U96). On Linux in a Wayland and in an X11 session.

### S6

**M6.1. Download between two computers** (C32, C52). Connected as in M4.1, share a file of about 1 GB and one with a Cyrillic name, and download both. *Expected:* the progress moves; the checksums are equal (`Get-FileHash`, `sha256sum`). Download the large one again under another name and use "Kill…" while it runs. *Expected:* the entry and the file are gone.

**M6.2. Show in folder** (C53). *Expected:* the file manager opens with the file selected.

**M6.3. Notifications** (A83). With the installed package, let a download end with the window in front, minimized, and behind another window. *Expected:* in front a message inside the window; otherwise a notification of the system with the name and the icon of DropFile. A click on it brings the window to the front with this download as the current row.

### S7

**M7.1. Link on a phone** (C60, C63). A phone in the same network. Create a link for a file without a password and scan it; one for a folder with a password and scan it; scan the second one again. *Expected:* the file arrives; the archive opens with the password from the dialog; the second scan of a link that works once gives an error, and the list shows it as "Used".

### S8

**M8.1. Tray** (U100, U102, U103). Windows 11; Ubuntu with its own desktop; one Linux desktop that shows no tray icons without an extension, for example Fedora with GNOME. *Expected:* on the first two the icon is there, changes when the daemon is stopped and started, and its menu does what U101 and U102 say; on Windows a click shows the window. On the third everything can be done in the window.

**M8.2. Background** (A72). Close the window with "Keep running". *Expected:* another computer can still download a shared file. Start DropFile again from the menu. *Expected:* the window is back with the same daemon. Close it with "Quit" and "Remember my choice", start, close. *Expected:* no question the second time.

### S9

**M9.1. Clean machines** (B61). Windows 11 and the newest Ubuntu LTS without Java, Node.js and DropFile. Install the published packages with nothing but `README.md`. *Expected:* every step is as described. The tested versions go into `README.md`, "Support".

**M9.2. Two users** (A60, B63). Windows, installed for all users. User A starts DropFile; "Switch user"; user B starts it. *Expected:* B gets the failure `port-in-use`, chooses another port, and both work. B sees none of the shares of A.

**M9.3. Moving from an archive** (B60). Follow the text of B60 with an archive installation that has a connection, a shared file and a finished download. *Expected:* the application shows all three, and the peer answers "Ping" without a new access key.

**M9.4. Seed variable for a program from the menu** (B62). Follow the text of B62 on both systems, sign in again, start DropFile from the menu. *Expected:* it runs, and `.installation.json` is only in the other folder.

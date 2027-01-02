# Spec: DropFile desktop

Status: planned (2026-12-31). Implemented through stage: 0 of 9. Requirements, files and names of a later stage are not in the repository yet.

DropFile desktop is an application for Windows and Linux with the daemon, a Java runtime and `dropf` inside. The user installs one package, opens a window, and can do there everything that `dropf` does. It is built with Electron, React, TypeScript and Vite.
These specs are written for someone who has only this repository.

## Reading order

| | File | What it answers |
|---|---|---|
| 1 | this file | How to read the others, what differs from the request, what is still open |
| 2 | [`architecture.md`](architecture.md) | Processes, modules, interfaces with signatures, IPC channels, the lifecycle of the daemon, security |
| 3 | [`ui.md`](ui.md) | Navigation, screens, the table, dialogs, forms, tray, notifications, keyboard, colours |
| 4 | [`commands.md`](commands.md) | Every command and option of `dropf`: screen, request, behaviour, errors |
| 5 | [`build-and-release.md`](build-and-release.md) | The project files in full, tests, packages, Java settings, scripts, CI, texts for the documents |
| 6 | [`implementation-plan.md`](implementation-plan.md) | The nine stages with steps, files, acceptance, tests and manual checks |

To implement a stage, read its section in the plan first and then the requirements that it lists. `CLAUDE.md` of the repository applies too; the rules in it that limit this work most are: no code that sets permissions on `conf/`, no change of the
handshake, the stores or the rate limiter, no compatibility with older versions, English for everything in the repository.

## Stages

| Stage | Result |
|---|---|
| S1 | Prototype: the packaged application starts the bundled daemon, gets the token and shows a table |
| S2 | Lifecycle of the daemon: failure screen, restart, another port, one instance, quitting; tests in CI |
| S3 | The table with refresh, errors, theme and keyboard; all lists about connections and shares |
| S4 | Connections, access keys, confirmation, forms, secrets, QR codes |
| S5 | Sharing files by dialog and by drag and drop |
| S6 | Browsing, downloads, notifications |
| S7 | Quickshare |
| S8 | Tray, running in the background, dropping anywhere |
| S9 | Packages published by CI, documents |

## Ids and marks

- **A**, **U**, **C**, **B** with a number are requirements, in `architecture.md`, `ui.md`, `commands.md` and `build-and-release.md`. **D** are decisions with their alternatives, **F** facts about the existing code, **M** manual checks, **R** rules for the work, **S1.1** and so on acceptance criteria.
- The column "Stage" of a requirement says when it is due. "From S7" inside a text means that this part is due later.
- **[P]**: confirmed with a prototype on 2026-12-30 and 2026-12-31, with Electron 45.8.3 on Windows 11 and in a container with Ubuntu 24.04.
- **[D]**: taken from the official documentation or the source code of the product in question.
- **[?]**: not verified. The text or the check next to it names the stage or the manual check that settles it. Only the section "macOS" has none, because no stage contains macOS.
- Lines of code refer to commit `12abe471`.
- Names of files, types, functions and tests are part of the spec. Whoever divides something differently changes the spec in the same commit.

## How to verify a stage

`BASE` is the last commit before the work on the stage began.

```
/verify-spec specs/electron/architecture.md specs/electron/ui.md specs/electron/commands.md specs/electron/build-and-release.md specs/electron/implementation-plan.md --base BASE
```

Before that, the line `Status:` of all six files names the stage that is finished. The rule of `/verify-spec` that a document names only what exists can hold completely only after S9. Until then its findings are read like this:

- A requirement whose tag is a finished stage, and a file, type, function, command or test that belongs to a finished stage, must exist and be tested. Everything else in the report about them is a "must fix" item.
- What belongs to a later stage is not due. Where a name belongs is in the sections "Steps" and "Tests" of the plan.
- After S9 the report has to be PASS without this distinction.

## Main decisions

| Question | Chosen | Reason in one sentence | Where |
|---|---|---|---|
| How does the application get the token? | The main process decrypts `.daemon.bin` itself | Works for every way the daemon was started, without a change in Java | D1 |
| Who talks to the daemon? | Only the main process | The page needs no network, and the token never reaches it | D2 |
| Where are `conf/` and `logs/`? | In a folder per user outside the program | The program folder is read-only, and an update must not touch the data | D3, A50 |
| What happens when the window closes? | The user is asked once, "Quit" ends the daemon | Neither downloads nor a forgotten daemon come as a surprise | D5, A72, A73 |
| And the idle shutdown? | Unchanged | The health check keeps the daemon awake, and an orphaned daemon ends by itself | D6 |
| Another DropFile or a busy port? | A clear failure with "Use another port…" | Nothing is taken over behind the user's back | D7 |
| Which packages? | NSIS installer; deb and tar.gz | They work with the sandbox and with a choice of the folder | D23, D24 |
| Which tool? | electron-builder in Docker | Both platforms from one computer, like the archives | D22, D29 |
| How does the build fit next to Maven? | `desktop/` is an npm project of its own, the jars come from the finished archive | Neither the poms nor the existing Dockerfiles change | D21, D25 |

## From the request to the requirements

| Requested | Covered by |
|---|---|
| Daemon, Java and `dropf` inside; the application starts the daemon and looks after it | B20, B21, B27, A60 to A69 |
| Windows and Linux; macOS described; no Termux, signing, automatic updates | B23 to B26; `build-and-release.md`, "macOS" and "Out of scope" |
| Few dependencies, no CDN | B2, B5, D10, A14 |
| The page does not depend on Electron | A2, A3, the interface `Backend` |
| Isolation, sandbox, Content Security Policy, no external content or links | A10 to A19 |
| Narrow IPC with checked arguments | A20 to A26 |
| Token and secrets not in logs, arguments or storage of the page | A17, A62, A80, A81, A27, U51 |
| Text from peers is only text | U4, C4, A34, A84, C32 |
| All commands and options | `commands.md`, "Commands" and "Options of all commands", C7 |
| Confirmation where `dropf` asks, "No" by default | C3, U40 |
| Rows instead of ids | C1, U21 |
| Masked secrets, QR code in the window | U8, U51, U75 |
| Screen for a daemon that does not start; new token after a restart | U12, `architecture.md`, "Start failures"; A44, A61 |
| System dialog and drag and drop, files or folders | D12, U90, U91, U96, A30 to A32 |
| Absolute path before the action, nothing without a confirmation, several files | U92 to U95, C41, C60 |
| One table component; selection by id that survives refresh, sorting and filter | U20 to U28 |
| Removal lists names, number and hidden rows; result for each | U41, U44, C5 |
| `rm-all` and `kill-all` as actions of their own | U43 |
| Loading, empty, error; 10,000 rows | U29, U30 |
| Tray, notifications, copying links and keys, no automatic start | U100 to U106, A82 to A84, C22, C63; `architecture.md`, "Out of scope" |
| Theme of the system, keyboard | U110 to U114 |

## Departures from the request

Everything else is done as requested. These points could not be, or a different solution is better.

1. **No dialog for "a file or a folder".** The system dialogs of Windows and Linux select one kind or the other. There are two buttons; drag and drop takes both (D12).
2. **No AppImage.** It starts the application without the sandbox and without a word where user namespaces are restricted, as on Ubuntu since 24.04. Linux gets deb and tar.gz (D24).
3. **Share accepts files only.** The daemon refuses folders there. A dropped folder is listed as unusable, with a button that leads to Quickshare, which takes folders (C42, U93).
4. **Actions name the peer that is shown.** `dropf` has forms without a peer, which act on the "current" one. In a window the current one can change between looking and clicking, so the fingerprint is always sent (D16).
5. **`browse ls <ids>` is the filter of the table**, and **`--ignore-error` is always on** for auto refresh: a window that silently stops refreshing would mislead (C31, U63).
6. **Stopping the daemon asks when something would be lost**, although `dropf daemon shutdown` does not (D20).
7. **The tray is an addition, not a condition.** Some Linux desktops show no tray, and the application cannot find out. Everything in its menu can be done in the window (U104).

## Open questions

| | Question for the maintainer | Until it is answered | Needed before |
|---|---|---|---|
| Q1 | Which application id? It becomes part of the installation: a later change installs a second copy | `io.github.inf4nt.dropfile` | the first release |
| Q2 | Which name and address stand in the deb as its maintainer? The field is required and everyone can read it | `address-not-decided@example.invalid`; B29 keeps it from being published | S9 |
| Q3 | Under which licence are the packages published? The repository has no licence file, and the archives are published without one, too | `UNLICENSED` in `package.json` | no date |
| Q4 | Is there a logo? | A drop with an arrow, drawn by `scripts/render-icons.cjs` | no date |

## Risks

| Risk | What the specs do about it |
|---|---|
| **The sandbox on a real Ubuntu.** The deb brings an AppArmor profile that no test could try in a container | M1.2 in the first stage; S1 stops if it fails |
| **The algorithm of the token file.** Web Crypto has ChaCha20-Poly1305 in Electron 45, but Node.js still calls this part "Active development" | The unit tests run inside Electron and fail at an upgrade that drops it; the replacement is named in `architecture.md`, "Reading the token" |
| **Size and memory.** Packages of 160 to 218 MB, about 560 MB installed, about 350 to 550 MB of memory for the window and 190 MB for the daemon | Stated in `README.md` of the project (B61); a smaller Java runtime is left for later (D25) |
| **The path of the Java runtime on Windows.** Java does not start from a folder with characters outside the code page of the system, and the folder for one user contains the user name | The failure says what to do, and the installer offers a folder for all users (D23) |
| **Two descriptions of the same data**, Java classes and TypeScript interfaces | A47 calls every endpoint of the real daemon; `CLAUDE.md` says what changes together (B64) |
| **Attaching trusts the port**, as `dropf` does | D8; solved together with `BACKLOG.md`, item 6 |
| **Unsigned packages.** SmartScreen warns, and a virus scanner may too | The text of B61; signing is out of scope |
| **Desktops differ**: tray, notifications, bringing a window to the front | M2.4, M6.3, M8.1; no function depends on them |
| **Electron 45 is supported until 2027-04-27** | `build-and-release.md`, "Upgrading Electron" |

## Found on the way

Not part of these specs, and no stage depends on them.

- The daemon recognizes network addresses by the name of the interface, and names such as `enp3s0` match nothing (F14). The application offers its own addresses instead (D19); `dropf` cannot.
- The branches `electron-windows-test` and `gui-test` hold earlier experiments. Nothing is taken from them. In the first one the daemon accepts every request without a token.

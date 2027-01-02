# Spec: TUI commands

Status: in progress (2026-12-31, revised 2027-01-01). Implemented through stage: 11 of 12.

Every command of `dropf` and where it is in `dropft`: screen, key, request, texts and errors. The parts of the screens and the map of the keys are described in [components.md](components.md), the classes in [architecture.md](architecture.md).

Line numbers belong to commit `12abe471`. `cli/` is `dropfile-cli/src/main/java/com/evolution/dropfilecli/`, `cmd/` is `cli/command/`, `daemon/` is `dropfile-daemon/src/main/java/com/evolution/dropfiledaemon/`. The DTOs are in `dropfile-common/src/main/java/com/evolution/dropfile/common/dto/`. Texts in quotes are exact. The mock-ups were drawn like those of `components.md` (see "About the mock-ups" there), and empty lines are left out in most of them.

## 1. Global options of the CLI

They are added to every command in `cmd/DropFileCliCommandLineRunner.java:99-147`.

| Option | In the TUI |
|---|---|
| `--live` | Always on: every section refreshes itself (section 3). Ctrl+R refreshes at once. |
| `--ignore-error` | Always on: a refresh that fails does not stop the next one. The status line shows the reason. |
| `--stacktrace` | "Details" in the error dialog. |
| `-y` | The answer "Yes" in the dialog; there is no way to switch the questions off. |
| `--list`, `--table` | Not needed. The section is the table, the details are the list. |
| `-h`, `--help` | Ctrl+G on every screen. `dropft --help` prints how to start it (`build-and-launch.md`, section 7). |

## 2. All commands

"Asks" says whether a confirmation dialog comes first. Everything that is `confirmable()` in the CLI asks (default No), and `shutdown` in addition. All calls go through `DaemonApi`; the endpoints are those of `DaemonClient` (`dropfile-client/src/main/java/com/evolution/dropfile/client/DaemonClient.java:36-199`). A request body that is a list of ids is a JSON array of `CriteriaEnvelope`. The TUI always sends the full id or fingerprint. "In the list" means an action without a key: it is only in the list of actions, which Ctrl+G opens.

| CLI command (aliases) | Screen | Key and action | Method of `DaemonApi` | Endpoint | Request | Response | Asks | Stage |
|---|---|---|---|---|---|---|---|---|
| `dropf` without arguments | `daemon` | open it | `info` | GET `/api/daemon/info` | - | `DaemonInfoResponseDTO` | - | 4 |
| `daemon status`, `status` (`daemon` = `d`) | `daemon` | open it | `info` | GET `/api/daemon/info` | - | `DaemonInfoResponseDTO` | - | 4 |
| `daemon start`, `start` | `daemon start` | Enter start | no request; `DaemonStarter`, then `DaemonProbe` | GET `/api/daemon/ping` | - | text `pong` | - | 3 |
| `daemon shutdown`, `shutdown` | `daemon` | shutdown, in the list | `shutdownDaemon` | POST `/api/daemon/shutdown` | - | - | yes (CLI: no) | 4 |
| `daemon cache-reset` | `daemon` | cache-reset, in the list | `resetCaches` | POST `/api/daemon/cache-reset` | - | - | - | 4 |
| `daemon gc` | `daemon` | gc, in the list | `collectGarbage` | POST `/api/daemon/garbage-collector` | - | - | - | 4 |
| `connections connect <address> --secret [key]` (`connections` = `c`, `connect` = `c`) | `connections trusted-out`, `current`, `discovery` | Ctrl+N connect, "access key" | `connect` | POST `/api/handshake` | `ApiHandshakeRequestDTO` | - | - | 8, discovery 10 |
| `connections connect <address> --fingerprint <fp>` | same | Ctrl+N connect, "peer ..." | `connectKnown` | POST `/api/handshake/extend` | `ApiHandshakeExtendRequestDTO` | - | - | 8, discovery 10 |
| `connections connect <address>` | same | Ctrl+N connect, "current peer" | `connectCurrent` | POST `/api/handshake/extend/current` | `ApiHandshakeExtendCurrentRequestDTO` | - | - | 8, discovery 10 |
| `connections current` | `connections current` | open it | `trustedOut` | GET `/api/handshake/trust/out` | - | list of `HandshakeApiTrustOutResponseDTO` | - | 8 |
| `connections trusted-out` (`out`, `o`) | `connections trusted-out` | open it | `trustedOut` | GET `/api/handshake/trust/out` | - | list of `HandshakeApiTrustOutResponseDTO` | - | 8 |
| `connections trusted-in` (`in`, `i`) | `connections trusted-in` | open it | `trustedIn` | GET `/api/handshake/trust/in` | - | list of `HandshakeApiTrustInResponseDTO` | - | 10 |
| `connections disconnect <fp>` | `connections trusted-out` | Ctrl+D disconnect | `disconnect`, once per row | POST `/api/handshake/disconnect/fingerprint` | `CriteriaEnvelope` | - | yes | 8 |
| `connections disconnect --current` | `connections current` | Ctrl+D disconnect | `disconnect` | POST `/api/handshake/disconnect/fingerprint` | `CriteriaEnvelope` | - | yes | 8 |
| `connections disconnect --all` | `connections trusted-out` | Ctrl+X disconnect all | `disconnectAll` | POST `/api/handshake/disconnect/all` | - | - | yes | 8 |
| `connections revoke <fp>` | `connections trusted-in` | Ctrl+D revoke | `revoke`, once per row | POST `/api/handshake/revoke/fingerprint` | `CriteriaEnvelope` | - | yes | 10 |
| `connections revoke --all` | `connections trusted-in` | Ctrl+X revoke all | `revokeAll` | POST `/api/handshake/revoke/all` | - | - | yes | 10 |
| `connections reconnect [fp]` | `connections trusted-out`, `current` | Ctrl+E reconnect | `reconnect` | POST `/api/handshake/reconnect/fingerprint` | `CriteriaEnvelope` | - | - | 8 |
| `connections ping [fp]` | `connections trusted-out`, `current` | Ctrl+Y ping | `ping` | POST `/api/connections/tunnel/ping` | `CriteriaEnvelope` | - | - | 8 |
| `connections traffic` | `connections traffic` | open it | `traffic` | GET `/api/connections/traffic` | - | list of `TunnelTrafficResponseDTO` | - | 10 |
| `connections access generate` (`access` = `a`, `generate` = `g`) | `connections access` | Ctrl+N generate | `generateAccessKey` | POST `/api/connections/access/generate` | `ApiConnectionsAccessGenerateRequestDTO` | `ApiConnectionsAccessInfoResponseDTO` | - | 7 |
| `connections access ls` | `connections access` | open it | `accessKeys` | GET `/api/connections/access/ls` | - | list of `ApiConnectionsAccessInfoResponseDTO` | - | 7 |
| `connections access show <id>` | `connections access` | Enter show | none: the row has all fields | - | - | - | - | 7 |
| `connections access rm <ids>` | `connections access` | Ctrl+D rm | `removeAccessKeys` | DELETE `/api/connections/access/rm` | list of ids | `ApiBatchOperationResult` | yes | 7 |
| `connections access rm-all` | `connections access` | Ctrl+X rm-all | `removeAllAccessKeys` | DELETE `/api/connections/access/rm-all` | - | - | yes | 7 |
| `connections browse ls [ids]` (`browse` = `b`) | `connections browse` | open it | `remoteFiles` | POST `/api/connections/browse/ls` | `ApiConnectionsBrowseLsRequestDTO` with an empty list | list of `ApiConnectionsBrowseLsResponseDTO` | - | 9 |
| `connections browse get <id> [--filename name]` (`get` = `g`) | `connections browse` | Ctrl+N get | `download`, once per row | POST `/api/connections/browse/get` | `ApiConnectionsBrowseGetRequestDTO` | `ApiConnectionsBrowseGetResponseDTO` | - | 9 |
| `connections discovery ls` | `connections discovery` | open it | `discovered` | GET `/api/connections/discovery/ls` | - | list of `ApiConnectionsDiscoveryLsResponseDTO` | - | 10 |
| `connections share ls` (`share` = `s`) | `connections share` | open it | `shares` | GET `/api/connections/share/ls` | - | list of `ApiConnectionsShareLsResponseDTO` | - | 5 |
| `connections share add <file> [--alias name] [--timeout ms]` | `connections share` | Ctrl+N add | `share` | POST `/api/connections/share/add`, header `X-Timeout-Ms` | `ApiConnectionsShareAddRequestDTO` | `ApiConnectionsShareLsResponseDTO` | yes | 5 |
| `connections share rm <ids>` | `connections share` | Ctrl+D rm | `removeShares` | DELETE `/api/connections/share/rm` | list of ids | `ApiBatchOperationResult` | yes | 5 |
| `connections share rm-all` | `connections share` | Ctrl+X rm-all | `removeAllShares` | DELETE `/api/connections/share/rm-all` | - | - | yes | 5 |
| `connections download ls [--status s] [--limit n]` (`download` = `d`) | `connections download` | open it, Ctrl+L status | `downloads` | POST `/api/connections/download/ls` | `ApiDownloadLsDTO.Request` without a status, with the largest limit | list of `ApiDownloadLsDTO.Response` | - | 9 |
| `connections download kill <ids>` | `connections download` | Ctrl+D kill | `killDownloads` | POST `/api/connections/download/kill` | list of ids | `ApiBatchOperationResult` | yes | 9 |
| `connections download kill-all` | `connections download` | Ctrl+X kill-all | `killAllDownloads` | POST `/api/connections/download/kill-all` | - | - | yes | 9 |
| `quickshare add <file> [--secret [password]] [--single-use b] [--secure b] [--qrcode b]` (`quickshare` = `q`) | `quickshare` | Ctrl+N add | `quickShare` | POST `/api/quickshare/add` | `ApiQuickShareAddRequestDTO` | `ApiQuickShareLsResponseDTO` | - | 6 |
| `quickshare ls` | `quickshare` | open it | `quickShares` | GET `/api/quickshare/ls` | - | list of `ApiQuickShareLsResponseDTO` | - | 6 |
| `quickshare show <id> [--qrcode b] [--qrcode-type t]` | `quickshare` | Enter show | none: the row has all fields | - | - | - | - | 6 |
| `quickshare rm <ids>` | `quickshare` | Ctrl+D rm | `removeQuickShares` | DELETE `/api/quickshare/rm` | list of ids | `ApiBatchOperationResult` | yes | 6 |
| `quickshare rm-all` | `quickshare` | Ctrl+X rm-all | `removeAllQuickShares` | DELETE `/api/quickshare/rm-all` | - | - | yes | 6 |

**Files or folders.** `share add` takes only regular files: the daemon refuses a folder with "File path is not a regular file: ..." (`daemon/service/SafePathResolverHelper.java:133-151`). `quickshare add` takes files and folders (`daemon/facade/ApiQuickShareFacade.java:46-110`). The modes of the picker follow from that.

## 3. Rules for all sections

Refresh periods, counted from the end of one load to the start of the next:

| Period | Sections | Why |
|---|---|---|
| 1 s | `connections download`, `connections traffic` | speeds change every second |
| 2 s | `connections share`, `access`, `trusted-out`, `trusted-in`, `current`, `discovery` | cheap requests, few changes |
| 5 s | `quickshare`, `daemon` | the daemon walks every shared folder for the size (`daemon/facade/ApiQuickShareFacade.java:136-152`) |
| 10 s | `connections browse` | every request goes through the tunnel to the peer |

The tables below name only the keys that belong to a section. Every section that is a table also has Ctrl+F (filter), Ctrl+O (sort) and Ctrl+R (refresh), and, if it has marks, Space and Ctrl+T. The Delete key does the same as Ctrl+D. All keys are in `components.md`, section 3.

An operation has one name. It is the title of its form, its question and its result, the text of the status line while it runs, the first line of its error dialog (followed by the name of the row or file, if there is one) and the start of a one-line result.

| Section | Operation names |
|---|---|
| `connections share` | "share add", "share rm", "share rm-all" |
| `quickshare` | "quickshare add", "quickshare rm", "quickshare rm-all" |
| `connections access` | "access generate", "access rm", "access rm-all" |
| `connections trusted-out`, `current`, `discovery` | "connections connect" |
| `connections trusted-out`, `current` | "ping", "reconnect", "disconnect"; in the first one also "disconnect all" |
| `connections browse` | "browse get" |
| `connections download` | "download kill", "download kill-all" |
| `connections trusted-in` | "revoke", "revoke all" |
| `daemon`, `daemon start` | "shutdown", "cache-reset", "gc"; "daemon start" |

| # | Stage | Requirement | Check |
|---|---|---|---|
| C1 | 4 | A section loads its data when it opens and again after its period, as long as it, or details that belong to it, is the top screen. Under a dialog or another screen it does not load. | `LiveScreenTest` |
| C2 | 4 | Ctrl+R drops a load that is running and starts a new one. | `LiveScreenTest` |
| C3 | 4 | While nothing was loaded yet, a failed load shows "Error: <reason>" in the content area. Later the old data stays and the status line says "Not updated since 18:20:07: <reason>", until a load succeeds. | `LiveScreenTest` |
| C4 | 4 | If a load or an operation fails with `UNAVAILABLE`, the screen `daemon start` opens above the section. When it closes, the section goes on, with its marks and its filter. | `LiveScreenTest` |
| C5 | 4 | While an operation runs, the status line shows its name with dots: "share rm...". When it ends without a table row to report, its message appears. | `LiveScreenTest` |
| C6 | 5 | An operation on rows first asks (`ConfirmDialog`: operation name as title, the question of the section, names, numbers). After Yes it sends one request with all ids, or one request per row where the table of section 2 says so. | `TableScreenTest` |
| C7 | 5 | The result of each row is: the word of the section ("removed") if its id is a key of `found` in `ApiBatchOperationResult`; "ambiguous" if it is a key of `ambiguous`; otherwise "not found". With one request per row: the word of the section, or "failed" with the reason. | `TableScreenTest` |
| C8 | 5 | With one request per row, a failed row does not stop the others. `UNAVAILABLE` stops them and opens `daemon start`. | `TableScreenTest` |
| C9 | 5 | After an operation on rows all marks are gone and the data is loaded again. If the question is answered with No, the marks stay. | `TableScreenTest` |
| C10 | 5 | Ctrl+X takes all rows of the section, whatever is marked or hidden. Its question shows the number of all rows and how many a filter hides. | `TableScreenTest` |
| C11 | 5 | If the section is left while an operation runs, its result still appears, above whatever is open then. | `TableScreenTest` |
| C12 | 5 | An action on rows is not available when the table has no rows. No screen asks for an id or a fingerprint. | tests of the sections; review |

## 4. Menu

`MenuScreen`, title `menu`. It is the first screen; Esc on it quits (K7, K9 in `components.md`). Its mock-up with a running daemon is in `components.md`, section 1. Without one:

```
dropft: menu
connections current                    █
connections trusted-out                █
connections trusted-in                 █
connections access                     █
connections browse                     █
connections discovery                  █
connections share                      █
connections download                   │
connections traffic                    │
Daemon: not available, see daemon start
Enter open  Esc quit  ^G actions
```

Entries in this order. An entry is in the menu from the stage that creates its screen.

| Entry | Description | Stage |
|---|---|---|
| `connections current` | the peer in use | 8 |
| `connections trusted-out` | peers you connected to | 8 |
| `connections trusted-in` | peers connected to you | 10 |
| `connections access` | keys for new connections | 7 |
| `connections browse` | files of the peer in use | 9 |
| `connections discovery` | known peers on the LAN | 10 |
| `connections share` | files offered to peers | 5 |
| `connections download` | downloads and progress | 9 |
| `connections traffic` | speed per peer | 10 |
| `quickshare` | links for any device | 6 |
| `daemon` | status, caches, shutdown | 4 |
| `daemon start` | start the daemon | 3 |

Each entry is one line of a `Toolkit.list`: the name in the first 25 columns, then the description. A description has at most 24 characters, so that the line and the scroll bar fit into 50 columns. Below 50 columns only the names are shown. The menu has no order, no filter and no marks.

The screen of the prototype (stage 1) stays as the last entry, `prototype`, until stage 5 and is deleted there.

| # | Stage | Requirement | Check |
|---|---|---|---|
| C13 | 3 | Up, Down, PgUp, PgDn, Home and End move the cursor, Enter opens the entry under it. A list that does not fit scrolls and has a scroll bar. After a section is closed, the cursor is on its entry. | `MenuScreenTest` |
| C14 | 3 | The menu asks for the state of the daemon when it opens and every 2 seconds. The status line shows `Daemon: checking...`, `Daemon: running` or `Daemon: not available, see daemon start`. | `MenuScreenTest` |
| C15 | 3 | If the first check after the start of `dropft` does not find a running daemon, the screen `daemon start` opens by itself. Later it opens from the menu with its entry. If the daemon is running then, it closes at once with the message of C16. | `MenuScreenTest` |

## 5. `daemon start`

`DaemonStartScreen`. It says why the daemon cannot be used and starts it. It opens from the menu (C15) and from every section (C4), and is never opened twice.

```
dropft: daemon start
The daemon is not running at
127.0.0.1:18181.

[ Start ]



Enter start  Esc menu  ^G actions
```

```
dropft: daemon start
A program answers at 127.0.0.1:18181,
but not as the daemon of this
installation (HTTP status 404).

A daemon that is starting looks like
this for some seconds. If it stays so,
another daemon or another program uses
the port.

Esc menu  ^G actions
```

A is the address `host:port` from the settings, HOME the folder of the installation.

| State from `DaemonProbe` | Text |
|---|---|
| no answer yet | "Looking for the daemon at A..." |
| `NOT_RUNNING` | "The daemon is not running at A." and the button `[ Start ]` |
| `NOT_RUNNING`, started without a launcher | in place of the button: "It cannot be started from here, because dropft was not started by its launcher. Start the daemon yourself." |
| `REJECTED` | "A program answers at A, but not as the daemon of this installation (<detail>)." and "A daemon that is starting looks like this for some seconds. If it stays so, another daemon or another program uses the port." |
| `TOKEN_UNREADABLE` | "The token of the daemon cannot be read from <secrets folder>." and the detail |
| `NO_ANSWER` | "The daemon at A does not answer." and the detail |
| after Enter on `[ Start ]` | "Starting the daemon... 7 s" and no button; after 60 seconds also: "It does not answer yet. Look into HOME/logs" |
| the process has ended | "The daemon stopped right after the start, exit code 1. Look into HOME/logs", then the text of the state, with the button if it is `NOT_RUNNING` |

| # | Stage | Requirement | Check |
|---|---|---|---|
| C16 | 3 | The state is checked every 500 ms. As soon as it is `RUNNING`, the screen closes, the message "The daemon is running" appears, and the screen below goes on. | `DaemonStartScreenTest` |
| C17 | 3 | The button `[ Start ]` is there only in the state `NOT_RUNNING`, when `dropft` knows its installation folder and no start is running. Without it Enter starts nothing and shows "Not available now: start" (K10 in `components.md`). | `DaemonStartScreenTest` |
| C18 | 3 | Enter on `[ Start ]` runs `bin/dropfd` (`bin\dropfd.cmd` on Windows) of the installation folder with the environment of `dropft`. If the file does not exist, the error dialog shows "Daemon start failed. Executable file not found: <path>". | `DaemonStarterTest`, `DaemonStartScreenTest` |
| C19 | 3 | The screen shows the seconds since the start. A start counts as successful only when the daemon answers a ping with 200 (`BACKLOG.md` item 19). | `DaemonStartScreenTest` |
| C20 | 3 | Esc goes to the menu and closes the sections above it. A daemon that is being started keeps starting. | `DaemonStartScreenTest` |
| C21 | 3 | The texts of the table above appear in their states, wrapped at words. | `DaemonStartScreenTest` |

A first start of the daemon took 13 to 15 seconds until the first 200 in a small container, so the texts must not call a start of that length a failure.

## 6. `daemon`

`DaemonScreen`, period 5 s. Sources: `cmd/daemon/`, `cmd/RootCommand.java:40-67`, `daemon/facade/ApiDaemonFacade.java:33-60`.

```
dropft: daemon
Address     127.0.0.1:18181
serverPort  18181
^R refresh  Esc back  ^G actions
```

Its list of actions, opened with Ctrl+G or Enter:

```
dropft: daemon
Address        127.0.0.1:18181
┌ Actions: daemon ─────────────────────┐
│ Enter runs a line. Esc: back,        │
│ Ctrl+Q: quit                         │
│            shutdown                  │
│            cache-reset               │
│            gc                        │
│ Ctrl+R     refresh                   │
└──────────────────────────────────────┘

Enter choose  Esc cancel
```

Values in this order (the first mock-up shows only two):

1. `dropft`: the version of the program (`Implementation-Version` of the jar; "development" without one);
2. `Address`: `host:port` from the settings;
3. `Secrets folder`, `Seed folder`: the absolute paths from the settings;
4. from `interfaces`: one value per address, label `wireless` or `ethernet` (the key of the map), text `<inetAddress>  <display>`;
5. `configuration`, then `systemInfo`: every entry with its key as the label.

| Key | Action | What happens |
|---|---|---|
| none | shutdown | asks "Stop the daemon? Running downloads stop, and access keys and quickshare links are lost.", then the message "The daemon is stopping". The next refresh finds no daemon, and `daemon start` opens. |
| none | cache-reset | message "The caches are reset" |
| none | gc | message "Stale state is removed" |
| Ctrl+R | refresh | |

| # | Stage | Requirement | Check |
|---|---|---|---|
| C22 | 4 | The values above are shown in this order and refreshed every 5 seconds. | `DaemonScreenTest` |
| C23 | 4 | shutdown, cache-reset and gc are in the list of actions and have no key. shutdown asks first, default No; the title of the dialog is "shutdown". cache-reset and gc run at once. | `DaemonScreenTest` |
| C24 | 4 | After shutdown the screen `daemon start` appears as soon as the daemon no longer answers. (It answers for about 2 more seconds.) | `DaemonScreenTest`; by hand |

## 7. `connections share`

`ShareScreen` with `ShareAdds`, period 2 s. Sources: `cmd/connections/share/`, `daemon/facade/ApiConnectionsShareFacade.java:49-87`.

Mock-ups of the table, the question, the result and the details are in `components.md`, sections 4, 6 and 8.

Columns:

| Column | Priority | Width | Cut | Text | Sorted by |
|---|---|---|---|---|---|
| Alias | 0 | 20-60 | middle | `alias` | text without case |
| Size | 1 | 9 | end | `size` | `DisplaySize.bytes` |
| State | 2 | 7 | end | `ok` if `accessible`, else `broken` | `accessible` |
| Id | 3 | 12 | end | `id` | text |
| Created | 4 | 16 | end | `created` | time |

Default order: newest first. The filter looks at `alias` and `resourcePath`. Name in dialogs: `alias`. No rows: "Nothing is shared. Press Ctrl+N to choose a file."

Details: Alias, Id, Size, State ("ok" or "missing or changed since it was added"), Path (`resourcePath`), Real path (`resourceRealPath`), SHA-256 (`hash`), Created.

| Key | Action | What happens |
|---|---|---|
| Enter | details | |
| Ctrl+N | add | picker "share add: choose a file" (mode `FILE`), form, question, then the file is added in the background |
| Ctrl+D | rm | question "Remove these files from the shared files? The files stay on the disk."; result word "removed" |
| Ctrl+X | rm-all | question "Remove all files from the shared files? The files stay on the disk."; message "All shared files removed" |

**Adding.** The form "share add" shows the path as a note and has two fields (label width 12):

| Field | Start value | Check | Sent as |
|---|---|---|---|
| Alias | empty | - | `alias`; `null` if empty, then the daemon takes the file name |
| Timeout, ms | `600000` | empty, or digits from 1 to 86400000: "Timeout must be 1 to 86400000 milliseconds" | the header `X-Timeout-Ms` and the timeout of the HTTP request; not sent if empty |

The check of the timeout is `Validators.pattern("\\d{1,8}", <text>)` and then `Validators.range(1, 86_400_000, <text>)`. Both let an empty field pass; `range` alone would answer letters with a text of its own.

The button is "Add" and has the focus. It closes the form, and then comes the question, title "share add": "The daemon calculates the SHA-256 checksum of the file first. Do not turn off the screen until this is done. Add the file?" with the alias or file name.

Why the timeout is prefilled: without it the daemon stops after 120 seconds (`dropfile-daemon/src/main/resources/application.properties:25`) and the client already after 70 seconds (its general request timeout), and both answers come too late to be helpful.

| # | Stage | Requirement | Check |
|---|---|---|---|
| C25 | 5 | Columns, order, filter, details and texts are as above. Sizes are ordered by their value, not as text. | `ShareScreenTest`, `DisplaySizeTest` |
| C26 | 5 | Ctrl+N leads through picker, form and question; only Yes adds the file. Esc in one of them ends the adding, nothing is sent. The path that is sent is absolute. | `ShareScreenTest` |
| C27 | 5 | Files are added one after another, because the daemon hashes one at a time and answers after that. The user can go on working, add more files and leave the section. | `ShareAddsTest` |
| C28 | 5 | While a file is added, the status line of this section shows "Adding report.pdf, SHA-256, 0:35, 2 waiting" (without the last part if none waits). | `ShareAddsTest` |
| C29 | 5 | After each file the message "Shared: report.pdf" appears, whatever screen is open. | `ShareAddsTest` |
| C30 | 5 | If a file fails, the error dialog "share add report.pdf" shows the reason and the next file is started. If the daemon is not available, the waiting files are dropped and one error dialog names them: "Not added: report.pdf, notes.txt". | `ShareAddsTest` |
| C31 | 5 | With an empty timeout field no header `X-Timeout-Ms` is sent. | `ShareScreenTest` with an HTTP server |

Errors of the daemon that a user can meet here: "File path is not a regular file: ...", "No file found: ...", "Access to daemon configuration or its parent directory is forbidden: ...", and an empty 400 when the time for hashing was too short. While a file is hashed, `share rm` waits for it; the other requests do not.

## 8. `quickshare`

`QuickShareScreen`, period 5 s. Sources: `cmd/quickshare/`, `daemon/facade/ApiQuickShareFacade.java:46-199`.

```
dropft: quickshare
  Name                           Time left Size      Options        Id
  notes.txt                      used      4.88KB    single         fake00000002
  photos/                        9:41      1.12GB    single, secure fake00000001
                                                                             1/2
Enter show  ^N add  ^D rm  ^X rm-all  Space mark  ^O sort  Esc back  ^G actions
```

```
dropft: quickshare
  Name                         Time left
  notes.txt                    used
  photos/                      9:41
                                     1/2
Enter show  ^N add  Esc back  ^G actions
```

Columns:

| Column | Priority | Width | Cut | Text | Sorted by |
|---|---|---|---|---|---|
| Name | 0 | 20-60 | middle | the last name in `resourcePath`, with `/` for a folder | text without case |
| Time left | 1 | 9 | end | `9:41`; "expired" when `expiredAt` is over; "used" when `expired` is true before that | `expiredAt` |
| Size | 2 | 9 | end | `size` | `DisplaySize.bytes` |
| Options | 3 | 14 | end | "single, secure", "single", "secure" or nothing | text |
| Id | 4 | 12 | end | `id` | text |

Default order: newest first. The filter looks at `resourcePath` and `id`. Name in dialogs: the Name column. No rows: "No links. Press Ctrl+N to choose a file or a folder."

Details (mock-ups in `components.md`, section 8):

1. "Link 1 of 2, wireless" with the full address; the label has this form also with one link: "Link 1 of 1, wireless". The order is external, wireless, ethernet. Tab and Shift+Tab go to the next and the previous link, if there are several.
2. For an ethernet link the note "A device in the wireless network may not reach an ethernet address."
3. "Password" with the password; without encryption: "none, the file is not encrypted".
4. "Time left".
5. The QR code of the link; none if the link is used or expired.
6. Path, Size, Id, Options, Real path, Created.

If there is no link (no address in a network and no external host), the first value is "Link" with `relative`, followed by the note "This machine has no address in a network. Open the path above at an address that reaches it.", and there is no QR code.

| Key | Action | What happens |
|---|---|---|
| Enter | show | details |
| Ctrl+N | add | picker "quickshare add: choose a file or a folder" (mode `FILE_OR_DIRECTORY`), form, then the details of the new link |
| Ctrl+D | rm | question "Remove these links? Downloads that are already running go on."; result word "removed" |
| Ctrl+X | rm-all | question "Remove all links? Downloads that are already running go on."; message "All links removed" |

The form "quickshare add" shows the path as a note (label width 28; mock-up in `components.md`, section 7):

| Field | Start value | Visible | Sent as |
|---|---|---|---|
| Single use | yes | always | `singleUse` |
| Secure (ZIP with a password) | yes | always | `secure` |
| Password (masked) | empty | if Secure is yes | `secret`; `null` if empty, then the daemon makes one |

The button is "Add" and has the focus, so Enter adds with the defaults of the CLI. The CLI does not ask here, so there is no question. While the request runs, the form shows "Adding...".

| # | Stage | Requirement | Check |
|---|---|---|---|
| C32 | 6 | Columns, order, filter, details and texts are as above. | `QuickShareScreenTest` |
| C33 | 6 | An empty password is sent as `null`, never as an empty string: the daemon would encrypt with the empty password (`daemon/facade/ApiQuickShareFacade.java:75-79`). | `QuickShareScreenTest` with an HTTP server |
| C34 | 6 | After adding, the details of the new link open with link, password, time left and QR code. (The CLI does not show the generated password when it prints the QR code, `cmd/quickshare/QuickShareAddCommand.java:81-88`.) | `QuickShareScreenTest` |
| C35 | 6 | The details follow the link: after it was used, "Time left" says "used" and the QR code is gone with the next refresh. | `QuickShareScreenTest` |
| C36 | 6 | The time left counts down every second between two refreshes. | `QuickShareScreenTest` |
| C37 | 6 | A phone in the same network opens the link after scanning the QR code. | by hand |

## 9. `connections access`

`AccessScreen`, period 2 s. Sources: `cmd/connections/access/`, `daemon/facade/ApiConnectionsAccessFacade.java:41-131`.

```
dropft: connections access
  Id                                                  Time left Created
  a42876e1bd2f52af838a07a6ad4ad98e552e3ac199d57cb1c0… 9:41      2026-12-31 18:20
                                                                             1/1
Enter show  ^N generate  ^D rm  ^X rm-all  Space mark  Esc back  ^G actions
```

```
dropft: connections access
  Id                           Time left
  a42876e1bd2f52af838a07a6ad4… 9:41
                                     1/1
Enter show  ^D rm  Esc back  ^G actions
```

Columns:

| Column | Priority | Width | Cut | Text | Sorted by |
|---|---|---|---|---|---|
| Id | 0 | 20-64 | end | `id` | text |
| Time left | 1 | 9 | end | as in `quickshare` | `expiredAt` |
| Created | 2 | 16 | end | `created` | time |

Default order: newest first. The filter looks at `id`. Name in dialogs: the first 12 characters of `id`. No rows: "No access keys. Press Ctrl+N to generate one for a new connection." The table never shows a key.

Details:

```
dropft: connections access: details
Access key      fake-fake-fake
Command 1 of 2  dropf connections connect http://192.0.2.10:18181 --secret
 ▄▄▄▄▄▄▄  ▄     ▄▄▄ ▄ ▄▄▄  ▄▄▄▄▄▄▄
 █ ▄▄▄ █ ▀█▄█▀ ▄ ▄▀█  █▀ █ █ ▄▄▄ █
 █ ███ █ ▀▀▄▀▄▄▄▄ ▀▀▄▀▄██▀ █ ███ █
 █▄▄▄▄▄█ █ █ ▄▀█▀▄ █ █▀█ █ █▄▄▄▄▄█
 ▄▄▄▄▄ ▄▄▄▄▄ █▀▄██▄▄ ▄▀▄ █▄ ▄ ▄ ▄
 ▀▀ █  ▄▀▀█ ▄▄  ▄█▀▄▀ █▀▀█▄█ ▄▀▀▄▀
 ▀█  ▀█▄▀▄█▀█  ▀█▀▄██▀▀   ▄▀▄█ ▀
 █▀█▄▄ ▄▀███ ▀██▄▀ ▄▀  ▀▀ ▀▀   ██▀
 ██ ▄▀▄▄ ▀█▀ █▀▄▄▄▄▄▀▄▀ ▀█▀▀██▀▀██
 ▀█▄▄▄ ▄▄  █▄▄  ▄█▀▄▀  ▄▀  ▀▄ ▄▀▄▀
  ▄▄▀  ▄█▄ ▀█  ▀▄ ▄██▀▀▀ ▄▄  ▄▀▀ ▀
 █▀▄█▀█▄█  █ ▀██▄█ ▄▀  ▄▀▄ ▀ ▄█ █▀
 █  ▄▀▀▄   ▀ █▀▄█▀▄▄ ▄▀▀█▄███▄▀▀▄
 ▄▄▄▄▄▄▄ █▄▀▄▄  ▄█ █▀ █▀▄█ ▄ █▀ ▄▀
 █ ▄▄▄ █ ▄  █  ▀▄▄▄██▀▀▀▀█▄▄▄█▀▀ █
 █ ███ █ █▀▄ ▀██▄█▀▀▀ ▄▀▄ ▀▄▀▀▀ ▀▀
 █▄▄▄▄▄█ ██  █▀▄▀▀▄▄▀▄▀▀▄▄██  ▀▀▄

Time left       9:41

Tab next command  Shift+Tab previous command  Esc back  ^G actions
```

1. "Access key" with `key`.
2. "Command 1 of 2" with the entry of `commands`, also "Command 1 of 1"; Tab and Shift+Tab go through them, if there are several. Without an entry: the note "This machine has no address in a network."
3. The QR code of the command, as `cmd/connections/access/AccessShowCommand.java:46-48` prints it. The key is not in it.
4. "Time left".
5. The note "In dropft on the other machine: connections trusted-out, Ctrl+N connect, then the address from the command and this key."
6. Id, Created.

| Key | Action | What happens |
|---|---|---|
| Enter | show | details |
| Ctrl+N | generate | a key is made at once and its details open |
| Ctrl+D | rm | question "Remove these access keys?"; result word "removed" |
| Ctrl+X | rm-all | question "Remove all access keys?"; message "All access keys removed" |

| # | Stage | Requirement | Check |
|---|---|---|---|
| C38 | 7 | Columns, order, filter, details and texts are as above. | `AccessScreenTest` |
| C39 | 7 | Ctrl+N sends `permanent: false` like the CLI (`cmd/connections/access/AccessGenerateCommand.java:24-26`) and opens the details of the new key. | `AccessScreenTest` with an HTTP server |
| C40 | 7 | The key is shown only in the details, not in the table, in a dialog or in a message. | `AccessScreenTest` |
| C41 | 7 | When a key was used or has expired, the daemon no longer lists it. Open details then say "No longer in the list". | `AccessScreenTest` |

## 10. `connections trusted-out` and `connect`

`TrustedOutScreen` with `ConnectForm`, period 2 s. Sources: `cmd/connections/`, `daemon/facade/ApiHandshakeFacade.java:335-486`.

```
dropft: connections trusted-out
  Address                          Peer         Current Session Last seen
  http://192.0.2.10:18181 +1       a42876e1bd2… yes     open    2026-12-31 18:20
  https://very-long-…e.example.com bd2f52af838…                 2026-12-30 18:20
                                                                             1/2
Enter details  ^N connect  ^Y ping  ^E reconnect  ^O sort  Esc back  ^G actions
```

```
dropft: connections trusted-out
  Address                   Peer
  http://192.0.2.10:18181 +1 a42876e1b…
  https://very-…example.com bd2f52af83…
                                     1/2
Enter details  Esc back  ^G actions
```

The daemon sends one row per address (`daemon/facade/ApiHandshakeFacade.java:473-486`). `DaemonApi.trustedOut` joins the rows with the same `remoteFp` into one `TrustedPeer`: its addresses, the last seen first. Current is the peer with the latest `updated`; that is how the daemon chooses it (`daemon/handshake/store/api/HandshakeTrustedOutStore.java:63-68`).

Columns:

| Column | Priority | Width | Cut | Text | Sorted by |
|---|---|---|---|---|---|
| Address | 0 | 22-60 | middle | the address seen last, and ` +1` for the number of others | text |
| Peer | 1 | 12 | end | `fingerprint` | text |
| Current | 2 | 7 | end | "yes" or nothing | current |
| Session | 3 | 7 | end | "open" if `sessionId` is not null, or nothing | that |
| Last seen | 4 | 16 | end | `lastSeen` of the address seen last | time |

Default order: latest `updated` first, so the current peer is on top. The filter looks at all addresses and the fingerprint. Name in dialogs: the Address column. No rows: "Not connected to any peer. Press Ctrl+N to connect."

Details: Address and Last seen for each address; Current; Session (`sessionId` or "none"); Fingerprint (`remoteFp`); Node fingerprint (`remoteNodeFp`); Own fingerprint (`currentFp`); Connected (`created`); Updated.

| Key | Action | What happens |
|---|---|---|
| Enter | details | |
| Ctrl+N | connect | the form below |
| Ctrl+Y | ping | the row under the cursor; message "ping: http://192.0.2.10:18181 answers" |
| Ctrl+E | reconnect | the row under the cursor; message "reconnect: http://192.0.2.10:18181 connected"; the peer becomes the current one |
| Ctrl+D | disconnect | question "Disconnect from these peers? To connect to them again you need a new access key."; result word "disconnected" |
| Ctrl+X | disconnect all | question "Disconnect from all peers? To connect to them again you need new access keys."; message "Disconnected from all peers" |

The form "connections connect" (label width 13; mock-ups in `components.md`, section 7):

| Field | Start value | Visible | Check |
|---|---|---|---|
| Address | empty; from `connections discovery` the address | always | not blank: "Address cannot be empty" |
| Connect with (a choice) | "access key"; from `connections discovery` the peer | always | - |
| Access key (masked) | empty | with "access key" | not blank: "Access key cannot be empty" |

"Address" has the focus first, and the button is "Connect". "Connect with" has up to three options: "access key"; "peer a42876e1bd2f" (the first 12 characters of the fingerprint of the peer under the cursor), if there is one; "current peer", if there is any trusted peer. The last two add the address to a peer that is already trusted and need no key. While the request runs, the form shows "Connecting...". After success it closes, the message is "Connected: <address>", and the peer is the current one.

| # | Stage | Requirement | Check |
|---|---|---|---|
| C42 | 8 | Columns, order, filter, details and texts are as above. One peer with several addresses is one row. | `TrustedOutScreenTest`, `DaemonApiTest` |
| C43 | 8 | The three options of the form send the three requests of section 2. The access key is sent without spaces at its ends. | `ConnectFormTest` with an HTTP server |
| C44 | 8 | If connecting fails, the form stays open with its values and the error dialog shows the reason, for example "Handshake client failed. Target address is unreachable POST http://192.0.2.10:18181/s/h". | `ConnectFormTest` |
| C45 | 8 | ping and reconnect act on the row under the cursor, whatever is marked. | `TrustedOutScreenTest` |
| C46 | 8 | disconnect sends one request per peer, with the full fingerprint. | `TrustedOutScreenTest` |

A wrong, used or expired access key gives "Handshake POST ... failed with status code 404. Expected 200". The TUI shows this text as it is; it does not add a guess about the reason.

## 11. `connections current`

`CurrentScreen`, period 2 s. It shows the details of section 10 for the current peer.

```
dropft: connections current
Address           http://192.0.2.10:18181
Last seen         2026-12-31 19:20:19 +02:00
Address           http://192.0.2.11:18181
Last seen         2026-12-31 19:10:19 +02:00
Session           open
Fingerprint
a42876e1bd2f52af838a07a6ad4ad98e552e3ac199d57cb1c0a9191b769a3dbd
Node fingerprint
bd2f52af838a07a6ad4ad98e552e3ac199d57cb1c0a9191b769a3dbda42876e1
Own fingerprint
bd2f52af838a07a6ad4ad98e552e3ac199d57cb1c0a9191b769a3dbda42876e1
Connected         2026-12-30 18:20:19 +02:00
Updated           2026-12-31 19:20:19 +02:00
^Y ping  ^E reconnect  ^N connect  ^D disconnect  Esc back  ^G actions
```

It reads the list of all trusted peers and not `/api/handshake/trust/out/latest`: that endpoint answers 400 when there is no peer, which is not an error for the user, and it holds one address only.

| Key | Action | What happens |
|---|---|---|
| Ctrl+Y | ping | as in section 10 |
| Ctrl+E | reconnect | as in section 10 |
| Ctrl+N | connect | the form of section 10; the peer is the current one, so there are the options "access key" and "current peer" |
| Ctrl+D | disconnect | question "Disconnect from this peer? To connect to it again you need a new access key." with the address as the name; message "disconnect: http://192.0.2.10:18181 disconnected" |
| Ctrl+R | refresh | |

| # | Stage | Requirement | Check |
|---|---|---|---|
| C47 | 8 | It shows the peer with the latest `updated`. Without a peer it shows "Not connected to any peer. Press Ctrl+N to connect.", and only connect and refresh are available. | `CurrentScreenTest` |
| C48 | 8 | disconnect removes the peer that was shown when the question opened, also if another one has become the current one since. | `CurrentScreenTest` |

## 12. `connections browse`

`BrowseScreen`, period 10 s. Sources: `cmd/connections/browse/`, `daemon/facade/ApiConnectionsBrowseFacade.java:33-104`. It shows the files of the current peer. Every load calls `trustedOut` first, and `remoteFiles` only if there is a peer: without one the daemon answers 400 and writes a stack trace into its log each time (`daemon/controller/GlobalControllerExceptionHandler.java:43-53`).

```
dropft: connections browse
  Alias                                  Size      Id           Created
  Annual report for the … 3 (signed).pdf 2.41MB    fake00000001 2026-12-31 18:20
                                                                             1/1
Enter details  ^N get  Space mark  ^T mark all  ^F filter  Esc back  ^G actions
```

```
dropft: connections browse
  Alias                        Size
  Annual report f…(signed).pdf 2.41MB
                                     1/1
Enter details  Esc back  ^G actions
```

Columns:

| Column | Priority | Width | Cut | Text | Sorted by |
|---|---|---|---|---|---|
| Alias | 0 | 20-60 | middle | `alias` | text without case |
| Size | 1 | 9 | end | `size` | `DisplaySize.bytes` |
| Id | 2 | 12 | end | `id` | text |
| Created | 3 | 16 | end | `created` | time |

Default order: by alias. The filter looks at `alias` and `id`. Name in dialogs: `alias`. No rows: "The peer shares no files."

Details: Alias, Id, Size, Peer (`fingerprint`), Created.

| Key | Action | What happens |
|---|---|---|
| Enter | details | |
| Ctrl+N | get | downloads the chosen rows |

**get.** With one chosen row a form "browse get" opens (label width 10): the alias and the size as notes, the field "File name" with the alias as start value (not blank: "File name cannot be empty"), the button "Get" with the focus. While the request runs, the form shows "Starting...". After success it closes, and the message is "Download started: <path>", the `filename` of the answer. With several chosen rows there is no form: each gets the name of the peer, one request per row, result word "started".

| # | Stage | Requirement | Check |
|---|---|---|---|
| C49 | 9 | Columns, order, filter, details and texts are as above. | `BrowseScreenTest` |
| C50 | 9 | Without a trusted peer no request goes to `/api/connections/browse/ls`; the table shows "Error: There is no connection. Connect to a peer in connections trusted-out first". | `BrowseScreenTest` with an HTTP server |
| C51 | 9 | get works as described for one and for several rows. | `BrowseScreenTest` |
| C52 | 9 | If the peer is offline, the rows that were loaded stay (C3). | `BrowseScreenTest` |

The daemon takes only the last part of the file name, so "dir/../evil.txt" is saved as "evil.txt". It refuses a file that is being downloaded already: "File download request is already running operationId ... file ...".

## 13. `connections download`

`DownloadScreen`, period 1 s. Sources: `cmd/connections/download/`, `daemon/facade/ApiDownloadFacade.java:27-117`.

```
dropft: connections download
  File                                  Done    Status      Speed      Size
  Annual report for the …3 (signed).pdf 3.88%   DOWNLOADING 11.10MB/s  1.40GB
  notes.txt                             100%    COMPLETED              4.88KB
                                                                             1/2
Enter details  ^D kill  ^X kill-all  ^L status  Space mark  Esc back  ^G actions
```

```
dropft: connections download
  File               Done    Status
  Annual r…ned).pdf  3.88%   DOWNLOADING
  notes.txt          100%    COMPLETED
                                     1/2
Enter details  Esc back  ^G actions
```

Columns:

| Column | Priority | Width | Cut | Text | Sorted by |
|---|---|---|---|---|---|
| File | 0 | 18-60 | middle | the last name in `file` | text without case |
| Done | 1 | 7 | end | the percentage in `progress` | its number |
| Status | 2 | 11 | end | `status` | order of the enum |
| Speed | 3 | 10 | end | `speed` with `/s`; nothing if it is null | `DisplaySize.bytes` |
| Size | 4 | 9 | end | the first size in `progress` | `DisplaySize.bytes` |
| Updated | 5 | 16 | end | `updated` | time |

`progress` has one of these forms (`daemon/facade/ApiDownloadFacade.java:98-113`): `0%`; `1.40GB/0 (0%)`; `1.40GB/55.50MB (3.88%)`; `4.88KB (100%)`. A text of another form is shown whole in the details, and Done and Size stay empty.

Default order: newest `created` first. The filter looks at `file` and `operation`. Name in dialogs: the File column. No rows: "No downloads. Files of a peer are in connections browse."

Details: File (`file`, the full path), Operation, Status, Progress, Speed, On the disk ("yes" or "no", from `accessible`), Peer (`fingerprint`), File id, Created, Updated.

| Key | Action | What happens |
|---|---|---|
| Enter | details | |
| Ctrl+D | kill | question "Stop these downloads and delete their files? Files that are complete are deleted too."; result word "killed" |
| Ctrl+X | kill-all | question "Stop all downloads and delete their files? Files that are complete are deleted too."; message "All downloads killed" |
| Ctrl+L | status | choice "Status": "all" and the values of `ApiDownloadLsDTO.Status` |

| # | Stage | Requirement | Check |
|---|---|---|---|
| C53 | 9 | Columns, order, filter, details and texts are as above. All downloads are shown, there is no limit. | `DownloadScreenTest` |
| C54 | 9 | A chosen status hides the other rows without a request and keeps their marks. The title then is "connections download: COMPLETED". The choice opens with the cursor on the status in use. It works together with the text filter. | `DownloadScreenTest` |
| C55 | 9 | The questions say that complete files are deleted too (root `README.md:366-376`). | `DownloadScreenTest` |

## 14. `connections trusted-in`

`TrustedInScreen`, period 2 s. Sources: `cmd/connections/TrustedInCommand.java`, `cmd/connections/RevokeCommand.java`.

```
dropft: connections trusted-in
  Peer                                 Session Updated          Created
  a42876e1bd2f52af838a07a6ad4ad98e552… open    2026-12-31 18:20 2026-12-31 18:20
                                                                             1/1
Enter details  ^D revoke  ^X revoke all  Space mark  Esc back  ^G actions
```

```
dropft: connections trusted-in
  Peer                           Session
  a42876e1bd2f52af838a07a6ad4ad… open
                                     1/1
Enter details  Esc back  ^G actions
```

Columns:

| Column | Priority | Width | Cut | Text | Sorted by |
|---|---|---|---|---|---|
| Peer | 0 | 20-64 | end | `remoteFp` | text |
| Session | 1 | 7 | end | "open" if `sessionId` is not null, or nothing | that |
| Updated | 2 | 16 | end | `updated` | time |
| Created | 3 | 16 | end | `created` | time |

Default order: latest `updated` first. The filter looks at `remoteFp`. Name in dialogs: the first 12 characters of `remoteFp`. No rows: "No peer has connected to this machine. Keys for that are in connections access."

Details: Fingerprint (`remoteFp`), Own fingerprint (`currentFp`), Session (`sessionId` or "none"), Created, Updated.

| Key | Action | What happens |
|---|---|---|
| Enter | details | |
| Ctrl+D | revoke | question "Revoke the access of these peers? To connect again they need a new access key."; result word "revoked" |
| Ctrl+X | revoke all | question "Revoke the access of all peers? To connect again they need new access keys."; message "The access of all peers is revoked" |

| # | Stage | Requirement | Check |
|---|---|---|---|
| C56 | 10 | Columns, order, filter, details and texts are as above. revoke sends one request per peer. | `TrustedInScreenTest` |

## 15. `connections discovery`

`DiscoveryScreen`, period 2 s, no marks. Sources: `cmd/connections/discovery/DiscoveryLsCommand.java`, `daemon/discovery/DiscoveryMulticastListener.java:59-110`.

```
dropft: connections discovery
Address                                            Peer         Since
http://192.0.2.10:18181 +2                         a42876e1bd2… 2026-12-31 18:20
                                                                             1/1
Enter details  ^N connect  ^F filter  ^O sort  ^R refresh  Esc back  ^G actions
```

```
dropft: connections discovery
Address                     Peer
http://192.0.2.10:18181 +2  a42876e1bd2…
                                     1/1
Enter details  ^N connect  ^G actions
```

The daemon lists only nodes that it already trusts: an announcement of an unknown node is ignored (`daemon/discovery/DiscoveryMulticastListener.java:74-83`). `fingerprint` is the fingerprint of the *node* (`nodeFingerprint` of `TrustedPeer`), not the one of the connection. `created` is the time when the node announced these addresses for the first time (lines 99-109 there), not when it was last seen; the column is called Since for that reason.

Columns:

| Column | Priority | Width | Cut | Text | Sorted by |
|---|---|---|---|---|---|
| Address | 0 | 22-60 | middle | the first address in text order, and ` +2` for the number of others | text |
| Peer | 1 | 12 | end | `fingerprint` | text |
| Since | 2 | 16 | end | `created` | time |

Default order: latest `created` first. The filter looks at all addresses and the fingerprint. No rows: "No known peer has announced itself in this network. Only peers of connections trusted-out can appear here."

Details: every Address, Node fingerprint, Since.

| Key | Action | What happens |
|---|---|---|
| Enter | details | |
| Ctrl+N | connect | connects to the node under the cursor |

**connect.** If the row has several addresses, the choice "Address" comes first. Then the trusted peers are loaded, and the form of section 10 opens with the address. The peer whose `nodeFingerprint` is the fingerprint of the row is chosen in "Connect with"; if several have it, the one with the latest `updated`; if none has it, "access key" is chosen.

| # | Stage | Requirement | Check |
|---|---|---|---|
| C57 | 10 | Columns, order, filter, details and texts are as above. | `DiscoveryScreenTest` |
| C58 | 10 | connect works as described for one address, several addresses, a known peer and an unknown one. | `DiscoveryScreenTest` |

## 16. `connections traffic`

`TrafficScreen`, period 1 s, no marks. Source: `cmd/connections/TrafficCommand.java`.

```
dropft: connections traffic
Peer                                  Download   Upload     Total down Total up
a42876e1bd2f52af838a07a6ad4ad98e552e… 999.99MB/s 0B/s       61.49MB    0B
                                                                             1/1
Enter details  ^F filter  ^O sort  ^R refresh  Esc back  ^G actions
```

```
dropft: connections traffic
Peer               Download   Upload
a42876e1bd2f52af8… 999.99MB/s 0B/s
                                     1/1
Enter details  Esc back  ^G actions
```

Columns:

| Column | Priority | Width | Cut | Text | Sorted by |
|---|---|---|---|---|---|
| Peer | 0 | 12-64 | end | `fingerprint` | text |
| Download | 1 | 10 | end | `download` with `/s` | `DisplaySize.bytes` |
| Upload | 2 | 10 | end | `upload` with `/s` | `DisplaySize.bytes` |
| Total down | 3 | 10 | end | `totalDownload` | `DisplaySize.bytes` |
| Total up | 4 | 9 | end | `totalUpload` | `DisplaySize.bytes` |

Default order: by fingerprint, so rows do not jump. The filter looks at `fingerprint`. No rows: "No traffic yet." Details: all fields.

| # | Stage | Requirement | Check |
|---|---|---|---|
| C59 | 10 | Columns, order, filter, details and texts are as above. | `TrafficScreenTest` |

## 17. What has no control of its own, and why

| Command or option | Why | Instead |
|---|---|---|
| `download ls --limit` | A limit saves lines on a console. The table scrolls and filters. | all downloads are loaded |
| `browse ls <ids>` | The ids are a filter for typed output. | the filter (Ctrl+F) finds a file by alias or id |
| `access show <id>`, `quickshare show <id>` as requests | `ls` already returns every field. | Enter on the row |
| `quickshare add --qrcode`, `quickshare show --qrcode` | They keep a long QR code out of the output. The details show it when it fits. | always shown |
| `quickshare show --qrcode-type` | It picks one kind of link. | Tab goes through all links, the kind is in the label |
| `quickshare add --secret` without a value | It asks for the password so that it is not in the process list. | the masked field |
| `disconnect --current`, `reconnect` and `ping` without a fingerprint | They mean the current peer. | the section `connections current`; the current peer is on top in `trusted-out` |
| `--list`, `--table`, `--ignore-error` | See section 1. | - |
| `--version`, `-h` of the CLI | They belong to a command line. | `dropft --version`, `dropft --help`, Ctrl+G |

| # | Stage | Requirement | Check |
|---|---|---|---|
| C60 | 12 | Every command of `dropf` has a row in section 2 or in this section, and does in `dropft` what the row says. | by hand: walk through `dropf --help` of every group and compare |

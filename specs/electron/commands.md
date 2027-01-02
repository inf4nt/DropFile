# Spec: DropFile desktop, commands

Status: planned (2026-12-31). Implemented through stage: 0 of 9. Requirements, files and names of a later stage are not in the repository yet.

Every command and option of `dropf`: where it is in the window, which request it sends, how it behaves and what goes wrong. Screens and dialogs are drawn in [`ui.md`](ui.md), the interface `Backend` is in
[`architecture.md`](architecture.md). Stage tags and marks are explained in [`README.md`](README.md).

## Context

`dropf` sends 40 different requests, all in `dropfile-cli/src/main/java/com/evolution/dropfilecli/client/DaemonClient.java:39-202`. Five properties of the daemon shape the behaviour below:

- **F10.** An id in a request is a prefix: every entry whose id starts with it matches. `dropf` needs that for typing.
- **F11.** `browse ls` and `browse get` work on the *current* connection, which is the trusted-out peer with the newest `updated`. The request cannot name another peer, although each row of the answer has a `fingerprint`.
- **F12.** `share add` calculates the checksum while it holds the write lock of the store. Adding a file empties the cache of the store, so the next `share ls` has to wait for a running `share add`.
- **F13.** A request body may have at most 131,072 bytes, on `/api/*` too.
- **F14.** The daemon recognizes network addresses by the name of the interface. Names such as `enp3s0` on Linux match nothing, and the answer then has no address and no link.

## Decisions

**D16. Every action names the peer that the user sees.** `dropf` has forms without a fingerprint that act on the current connection (`connect <address>`, `reconnect`, `ping`, `disconnect --current`). In a window the current connection can change
between the last refresh and the click. **Chosen:** the application always sends the fingerprint it shows. Four requests of `dropf` are therefore not used: `POST /api/handshake/extend/current`, `POST /api/handshake/reconnect/current`,
`POST /api/handshake/disconnect/current` and the ping without a body.

**D17. Browse compares before it downloads.** Because of F11, a download could go to another peer than the one whose list is shown. Options: ignore it; change the API of the daemon; compare first. **Chosen:** compare first. The main process reads the current connection before
each download and refuses if it is not the peer of the row. A change in the moment between the two requests remains possible; the ids are random, so the daemon then answers that there is no such file.

**D18. Several rows.** Where the daemon takes a list (all `rm` and `kill`), one request is sent. Where it takes one criterion (`disconnect`, `revoke`, `browse get`, `share add`, `quickshare add`), the requests are sent one after another with a result for each.

**D19. Own addresses when the daemon finds none.** Because of F14, a quickshare link on many Linux machines has neither an address nor a QR code. Options: show the relative path as `dropf` does; change the daemon; let the application add the addresses.
**Chosen:** the application offers the IPv4 addresses it sees itself, marked as such. The daemon should learn these names, but that is a separate change.

**D20. Stopping asks when something would be lost.** `dropf daemon shutdown` does not ask. In a window it is one click away from other buttons. **Chosen:** the question of A73, only if there is something to lose.

## General requirements

The last column names the test file under `desktop/test/`.

| # | Stage | Requirement | Check |
|---|---|---|---|
| C1 | S1 | An id is always sent complete, as the daemon returned it, in the form `{"value":"<id>"}`. No field of the application asks for an id. | `unit/operations.test.ts` |
| C2 | S4 | After a change the affected list is loaded again at once: connections change the strip, Trusted out, Trusted in, Browse; the others their own list. | `e2e/connections.test.ts`, from S5 also `e2e/share.test.ts` |
| C3 | S4 | Exactly the operations that ask in `dropf` ask in the application: disconnect, revoke, access rm and rm-all, download kill and kill-all, share add, rm and rm-all, quickshare rm and rm-all. In addition "Stop…", "Quit" and a change of the port ask as in A73, with a message box of the system. All others start at once. | `e2e/confirm.test.ts` and the test of each screen |
| C4 | S3 | The message of the daemon is shown unchanged as daemon text (U4). The application adds an explanation where this file says so. | `e2e/table.test.ts` |
| C5 | S4 | In the answer to a batch, `found` is shown as "Removed" ("Killed" for downloads), `notFound` as "Was already gone", `ambiguous` as "Not removed: the id matches several entries". | `unit/operations.test.ts`, `e2e/confirm.test.ts` |
| C6 | S4 | A batch of more than 1,000 ids is sent in parts of 1,000, one after another, and the answers are joined (F13). If a part fails, the rest is not sent, and the error ends with "N of M entries were processed." | `unit/operations.test.ts` |
| C7 | S9 | Every row of the tables "Commands" and "Requests" is implemented, and `src/main/daemon-endpoints.ts` has exactly the 37 constants of the table "Requests". | `integration/real-daemon.test.ts` (A47: it goes through all constants and fails for one that it does not call), review |

## Commands

Aliases are in brackets. "Row" is the current or marked row, so nothing has to be typed.

### Connections (`dropf connections`, `c`)

| Command | Screen, action | `Backend` | Requirements |
|---|---|---|---|
| `connect` (`c`) `<address> --secret`, `-s` | Trusted out, strip: "Connect…", with an access key | `connections.connect` | C13 |
| `connect <address> --fingerprint`, `-f` | the same form, "a peer I am already connected to" | `connections.connect` | C13 |
| `connect <address>` | the same; the current peer is preselected | `connections.connect` | C13, D16 |
| `current` | Connection strip | `connections.current` | C10 |
| `trusted-out` (`out`, `o`) | Trusted out | `connections.trustedOut` | C11 |
| `trusted-in` (`in`, `i`) | Trusted in | `connections.trustedIn` | C12 |
| `reconnect` | Strip: "Reconnect" | `connections.reconnect` | C14 |
| `reconnect <fingerprint>` | Trusted out: "Make current"; Discovery: "Reconnect" | `connections.reconnect` | C14 |
| `disconnect <fingerprint>` | Trusted out: "Disconnect…" | `connections.disconnect` | C15 |
| `disconnect --current` | Strip: "Disconnect…" | `connections.disconnect` | C15 |
| `disconnect --all` | Trusted out: "Disconnect all…" | `connections.disconnect` | C15 |
| `revoke <fingerprint>` | Trusted in: "Revoke…" | `connections.revoke` | C16 |
| `revoke --all` | Trusted in: "Revoke all…" | `connections.revoke` | C16 |
| `ping`, `ping <fingerprint>` | Strip and Trusted out: "Ping" | `connections.ping` | C17 |
| `traffic` | Traffic | `connections.traffic` | C18 |
| `discovery ls` | Discovery | `connections.discovered` | C19 |
| `access` (`a`) `generate` (`g`) | Access keys: "Generate" | `access.generate` | C20 |
| `access ls` | Access keys | `access.list` | C21 |
| `access show <id>` | Access keys: "Show…" | `access.show` | C22 |
| `access rm <ids>` | Access keys: "Remove…" | `access.remove` | C23 |
| `access rm-all` | Access keys: "Remove all…" | `access.removeAll` | C23 |
| `browse` (`b`) `ls` | Browse | `browse.list` | C30 |
| `browse ls <ids>` | none, see C31 | none | C31 |
| `browse get` (`g`) `<id> --filename`, `-f` | Browse: "Download…", field "Save as" | `browse.download` | C32, C33 |
| `share` (`s`) `ls` | Share | `shares.list` | C43 |
| `share add <file> --alias --timeout` | Share: "Add files…", drop; fields "Name for peers" and "Time limit per file" | `shares.add` | C40, C41, C42 |
| `share rm <ids>` | Share: "Remove…" | `shares.remove` | C44 |
| `share rm-all` | Share: "Remove all…" | `shares.removeAll` | C44 |
| `download` (`d`) `ls --status`, `-s`, `--limit`, `-limit` | Downloads, fields "Status" and "At most … per status" | `downloads.list` | C50 |
| `download kill <ids>` | Downloads: "Kill…" | `downloads.kill` | C52 |
| `download kill-all` | Downloads: "Kill all…" | `downloads.killAll` | C52 |

### Quickshare (`dropf quickshare`, `q`)

| Command | Screen, action | `Backend` | Requirements |
|---|---|---|---|
| `add <file>` | Quickshare: "Share a file…", "Share a folder…", drop; tray | `quickshares.add` | C60 |
| `add --secret` | Field "Use this one" | `quickshares.add` | C61 |
| `add --secure`, `--single-use` | Check boxes "Protect with a password", "Link works once" | `quickshares.add` | C60 |
| `add --qrcode` | The dialog with the link always shows the QR code | none | C63 |
| `ls` | Quickshare | `quickshares.list` | C62 |
| `show <id> --qrcode-type` | "Show…", choice of the address | `quickshares.show` | C63 |
| `show --qrcode false` | none: the link and all fields are next to the QR code and in the details | none | C63 |
| `rm <ids>` | "Remove…" | `quickshares.remove` | C64 |
| `rm-all` | "Remove all…" | `quickshares.removeAll` | C64 |

### Daemon (`dropf daemon`, `d`; `dropf start`, `status`, `shutdown` are the same commands)

| Command | Screen, action | `Backend` | Requirements |
|---|---|---|---|
| `start` | Automatic at the start of the application; "Start", "Try again"; tray | `daemon.start` | C70 |
| `status` | Daemon: information; state in the navigation and the tray | `daemon.info`, `daemon.state` | C71 |
| `shutdown` | Daemon: "Stop…"; tray | `daemon.shutdown` | C72 |
| `cache-reset` | Daemon: "Reset caches" | `daemon.resetCache` | C73 |
| `gc` | Daemon: "Clean up now" | `daemon.collectGarbage` | C74 |

### Options of all commands

| Option | In the application | Requirements |
|---|---|---|
| `--live` | Auto refresh of every list except Browse | U60 to U63 |
| `--ignore-error` | A failed refresh keeps the old rows, and auto refresh goes on. `dropf` stops without the option; a window that stops refreshing without a visible reason would mislead, so there is no switch | U63 |
| `-y` | None on purpose: the dialog with "No" as the default replaces it | U40, C3 |
| `--list`, `--table` | None: the table and the details show the same values | U20, U28 |
| `--stacktrace` | "Show details" of an error | U55 |
| `--help`, `-h` | None: every field has a label, and empty screens say what to do | U29 |
| `--version`, `-V` | Bottom of the screen Daemon | C71 |
| `dropf` without a command (banner, system information, configuration of the CLI) | Daemon: information about the daemon. The configuration of the CLI has no meaning here | C71 |

## Requests

`Endpoint` constants in `src/main/daemon-endpoints.ts`. "Criterion" is `{"value":"<id>"}`, "Criteria" a JSON array of them. Answers are the interfaces of `src/shared/model.ts`; "empty" is status `200` without a body.

| Constant | Request | Body | Answer |
|---|---|---|---|
| `ping` | `GET /api/daemon/ping` | none | the text `pong` |
| `info` | `GET /api/daemon/info` | none | `DaemonInfo` |
| `shutdown` | `POST /api/daemon/shutdown` | none | empty |
| `cacheReset` | `POST /api/daemon/cache-reset` | none | empty |
| `garbageCollector` | `POST /api/daemon/garbage-collector` | none | empty |
| `handshake` | `POST /api/handshake` | `{"address","secret"}` | empty |
| `handshakeExtend` | `POST /api/handshake/extend` | `{"address","fingerprint":Criterion}` | empty |
| `reconnect` | `POST /api/handshake/reconnect/fingerprint` | Criterion | empty |
| `disconnect` | `POST /api/handshake/disconnect/fingerprint` | Criterion | empty |
| `disconnectAll` | `POST /api/handshake/disconnect/all` | none | empty |
| `revoke` | `POST /api/handshake/revoke/fingerprint` | Criterion | empty |
| `revokeAll` | `POST /api/handshake/revoke/all` | none | empty |
| `trustedIn` | `GET /api/handshake/trust/in` | none | list of `TrustedIn` |
| `trustedOut` | `GET /api/handshake/trust/out` | none | list of `TrustedOut` |
| `latestTrustedOut` | `GET /api/handshake/trust/out/latest` | none | `TrustedOut` |
| `traffic` | `GET /api/connections/traffic` | none | list of `PeerTraffic` |
| `tunnelPing` | `POST /api/connections/tunnel/ping` | Criterion | empty |
| `discovered` | `GET /api/connections/discovery/ls` | none | list of `DiscoveredPeer` |
| `accessGenerate` | `POST /api/connections/access/generate` | `{"permanent":false}` | `AccessKey` |
| `accessList` | `GET /api/connections/access/ls` | none | list of `AccessKey` |
| `accessShow` | `POST /api/connections/access/show` | Criterion | `AccessKey` |
| `accessRemove` | `DELETE /api/connections/access/rm` | Criteria | `BatchResult` |
| `accessRemoveAll` | `DELETE /api/connections/access/rm-all` | none | empty |
| `browseList` | `POST /api/connections/browse/ls` | `{"criteriaEnvelopes":[]}` | list of `RemoteFile` |
| `browseGet` | `POST /api/connections/browse/get` | `{"fileIdCriteriaEnvelope":Criterion,"filename"}` | `StartedDownload` |
| `shareList` | `GET /api/connections/share/ls` | none | list of `SharedFile` |
| `shareAdd` | `POST /api/connections/share/add` | `{"resourcePath","alias"}`, header `X-Timeout-Ms` | `SharedFile` |
| `shareRemove` | `DELETE /api/connections/share/rm` | Criteria | `BatchResult` |
| `shareRemoveAll` | `DELETE /api/connections/share/rm-all` | none | empty |
| `downloadList` | `POST /api/connections/download/ls` | `{"status","limit"}` | list of `Download` |
| `downloadKill` | `POST /api/connections/download/kill` | Criteria | `BatchResult` |
| `downloadKillAll` | `POST /api/connections/download/kill-all` | none | empty |
| `quickshareAdd` | `POST /api/quickshare/add` | `{"resourcePath","singleUse","secure","secret"}` | `QuickshareLink` |
| `quickshareList` | `GET /api/quickshare/ls` | none | list of `QuickshareLink` |
| `quickshareShow` | `POST /api/quickshare/show` | Criterion | `QuickshareLink` |
| `quickshareRemove` | `DELETE /api/quickshare/rm` | Criteria | `BatchResult` |
| `quickshareRemoveAll` | `DELETE /api/quickshare/rm-all` | none | empty |

These are 37 of the 40 requests of `dropf`; the other three are the forms for the current connection (D16).

## Behaviour: connections

| # | Stage | Requirement | Check |
|---|---|---|---|
| C10 | S4 | The strip shows the answer of `connections.current` and refreshes every 5 s while the window is visible. `null` means "Not connected". "Ping", "Reconnect" and "Disconnect…" send the fingerprint that the strip shows. | `e2e/connections.test.ts` |
| C11 | S3 | `trusted-out`: the rows are grouped by `remoteFp` (D15). The row whose `remoteFp` is the one of the strip has the mark "Current" (from S4). | `unit/peers.test.ts`, `e2e/table.test.ts` |
| C12 | S3 | `trusted-in`: one row per entry. | `e2e/table.test.ts` |
| C13 | S4 | "Connect…" opens the form of "Form: connect" below and sends `handshake` or `handshakeExtend`. Success: "Connected to `<address>`". On an error of the first form the explanation "If the address is right, the key may have been used already or be older than 10 minutes. Ask for a new one." is added. | `e2e/connections.test.ts` |
| C14 | S4 | Reconnect sends the fingerprint. The daemon tries all known and announced addresses for up to 10 s and makes the peer the current connection. Success: "Connected to `<short fingerprint>`". On Discovery the fingerprint is the `remoteFp` of the peer in the row, not the node fingerprint. | `e2e/connections.test.ts` |
| C15 | S4 | Disconnect, one request per target row, asks "Disconnect from N peers?" with "The keys of these connections are deleted on this computer. To connect again you need a new access key from the other side." Success: "Disconnected from `<name>`". | `e2e/connections.test.ts` |
| C16 | S4 | Revoke, one request per target row, asks "Revoke access for N machines?" with "They cannot use this computer any more. To let them in again, create a new access key." Success: "Access revoked for `<name>`". | `e2e/connections.test.ts` |
| C17 | S4 | Ping shows "`<short fingerprint>` answered in 34 ms". The time is measured by the main process around the request. | `e2e/connections.test.ts` |
| C18 | S3 | `traffic`: a fingerprint that the daemon returns twice is shown once, with the first values. | `unit/peers.test.ts` |
| C19 | S3 | `discovery ls`: each row shows the trusted-out peer with the same `remoteNodeFp`, the one with the newest `updated` if there are several. | `unit/peers.test.ts` |

### Form: connect

```
┌ Connect to a peer ───────────────────────────────────────────────────────┐
│ Address      [ 192.168.1.20:18181                                      ] │
│              host:port, or an address that starts with http:// or https:// │
│ Connect with (•) an access key                                           │
│                  [ ••••-••••-••••                         ] [Show]        │
│              ( ) the keys of a peer I am already connected to            │
│                  [ 3fa9c21b7e04…  http://192.168.1.20:18181 (current)  ▾] │
│                                                     [Cancel] [Connect]   │
└──────────────────────────────────────────────────────────────────────────┘
```

| Field | Rule | Text at the field |
|---|---|---|
| Address | White space at both ends is removed. With `http://` in front, if it has no scheme, it must be a URL with the scheme `http` or `https`, a host, and no user name, password, query or fragment | "Enter host:port or an address that starts with http:// or https://" |
| Address without a port and without `https` | Allowed. A note under the field, not an error: the daemon then uses port 80 | "Without a port, port 80 is used. A DropFile daemon usually listens on 18181." |
| Access key | White space at both ends is removed, letters are made lower case. Pattern `^[0-9a-hjkmnp-tv-z]{4}(-[0-9a-hjkmnp-tv-z]{4}){2}$` | "An access key looks like k7m2-9xqa-4h1d" |
| Peer | One of Trusted out; the second choice is disabled if there is none | |

The second choice adds an address to an existing connection: the peer proves its identity with its keys, and no access key is needed. The address is sent as typed; the daemon adds the scheme.

## Behaviour: access keys

| # | Stage | Requirement | Check |
|---|---|---|---|
| C20 | S4 | "Generate" sends `{"permanent":false}` and opens the dialog "Access key" with the answer. | `e2e/access.test.ts` |
| C21 | S4 | The list shows no key itself, only id and time. A key that was used, removed or has expired disappears with the next refresh. | `e2e/access.test.ts` |
| C22 | S4 | The dialog loads the key with `access.show`. The addresses are the first words of the entries in `commands` that start with `http://` or `https://`, in the order of the daemon. The command shown and drawn as a QR code is the entry itself. If `commands` is empty, the application offers its own addresses (D19): `http://<address>:<port>` and `dropf connections connect http://<address>:<port> --secret`, with the note "The daemon did not recognize a network address. These are the addresses of this computer." If the key disappears from the list while the dialog is open, the dialog says "This key was used, was removed or has expired." and hides key and QR code. | `unit/addresses.test.ts`, `e2e/access.test.ts` |
| C23 | S4 | Remove asks "Remove N access keys?" with "They can no longer be used to connect. Existing connections stay." Success: "Access key removed". | `e2e/access.test.ts` |

## Behaviour: browse

| # | Stage | Requirement | Check |
|---|---|---|---|
| C30 | S6 | The list is loaded when the screen is opened, with "Refresh", and when the current connection changes. It is not refreshed automatically. | `e2e/browse.test.ts` |
| C31 | S6 | `browse ls <ids>` exists to shorten the output of the terminal. The filter does this without another request to the peer, so the list is always loaded completely. | review |
| C32 | S6 | "Download…" on one row opens a dialog with the name, the size, the downloads folder and the field "Save as", filled with the alias. `filename` is sent if it differs from the alias, otherwise `null`. A name with `/` or `\`, only of dots and spaces, or longer than 200 bytes in UTF-8 is refused at the field. Before the request the current connection is compared with the `fingerprint` of the row (D17); if it differs: "The current connection has changed since this list was loaded. Nothing was downloaded." and the list is loaded again. Success: "Downloading to `<path>`" with the path from the answer. | `unit/operations.test.ts`, `e2e/browse.test.ts` |
| C33 | S6 | On several rows the dialog lists the names without the field "Save as". The files are started one after another as in U94. | `e2e/browse.test.ts` |

Errors that the daemon reports for a download, shown at the file: the file exists already ("File download request failed. File already exists: …", with one row the focus goes back to "Save as"), it is already being downloaded, 10 downloads are active
("No available permits. Current: 10 total: 10", with the explanation "At most 10 downloads run at the same time. Try again when one has finished.").

## Behaviour: share

| # | Stage | Requirement | Check |
|---|---|---|---|
| C40 | S5 | The field "Time limit per file" is a whole number of seconds from 1 to 86400 or empty. With a value the header `X-Timeout-Ms` is sent with it in milliseconds, and the application waits 10 s longer than that. Without a value no header is sent, and the application waits 130 s, because the daemon stops after 120 s by default. | `unit/operations.test.ts` |
| C41 | S5 | After the confirmation the files are added one after another. After each file, and before the next one is sent, the list of shares is loaded. This fills the cache of the daemon; without it the list and every peer that browses would wait for the next checksum (F12). | `unit/operations.test.ts`, `e2e/share.test.ts` |
| C42 | S5 | Only files are accepted, as in `dropf`; the daemon refuses a folder with "File path is not a regular file". The name for peers is sent as `alias` if it differs from the file name, otherwise `null`. A name is checked like "Save as" in C32. | `e2e/share.test.ts` |
| C43 | S3 | `share ls` with the state from `accessible`. | `e2e/table.test.ts` |
| C44 | S5 | Remove asks "Stop sharing N files?" with "Peers can no longer download them. The files stay on this computer." Success: "`<name>` is no longer shared". | `e2e/share.test.ts` |

The daemon refuses its own `conf/` folder, the folders of the secrets and of the seed, everything inside them and every folder above them ("Access to daemon configuration or its parent directory is forbidden"). For quickshare this includes the home directory of the user,
because the data folder is inside it. The explanation "DropFile does not share the folder that holds its own keys, or a folder that contains it." is added to this message.

## Behaviour: downloads

| # | Stage | Requirement | Check |
|---|---|---|---|
| C50 | S6 | "Status" sends the value in capitals or `null`, "At most … per status" the number or `0`. The daemon applies the limit to each status separately and returns the oldest entries; the field has the hint "oldest first". A change loads the list at once. | `e2e/downloads.test.ts` |
| C51 | S6 | Rows that are not accessible are marked and counted as in `ui.md`, "Downloads". `DOWNLOADING` rows are left out of the count. | `e2e/downloads.test.ts` |
| C52 | S6 | Kill asks "Kill N downloads and delete their files?" with "Running downloads stop and cannot be resumed. The files are deleted from the disk, completed ones too. There is no trash." The list in the dialog shows the status after each name. "Kill all…" asks the same for all entries. Success: "`<name>` was removed and its file deleted". | `e2e/downloads.test.ts` |
| C53 | S6 | "Show in folder" sends the operation id. The main process loads the list, checks that the operation is `COMPLETED` and `accessible`, and shows the file from the answer. Otherwise: "The file is no longer there." | `unit/operations.test.ts`, `e2e/downloads.test.ts` |

`dropf` shows deleted files as "Inaccessible resources detected"; the application does the same with the count above the table. An error while deleting a file is only in the log of the daemon, `kill` answers with success all the same.

## Behaviour: quickshare

| # | Stage | Requirement | Check |
|---|---|---|---|
| C60 | S7 | The form has the choices of `ui.md`, "Quickshare", with the defaults of `dropf`: protected, generated password, works once. Files and folders are allowed. Every path gets a request of its own. One path: the dialog with its link opens. Several: a list with the result of each and "Show…". | `e2e/quickshare.test.ts` |
| C61 | S7 | `secret` is `null` for "Generate one" and without protection, because the daemon ignores a password then. An own password must contain a character that is not white space ("The password cannot be empty") and is used for all paths of the form. | `unit/operations.test.ts`, `e2e/quickshare.test.ts` |
| C62 | S7 | The list also shows used and expired links, as `dropf` does. The daemon keeps them until they are removed or it stops. | `e2e/quickshare.test.ts` |
| C63 | S7 | The dialog loads the link with `quickshares.show` and then follows the list. The addresses are offered in the order of `dropf`: external, wireless, ethernet; the first is selected. Ethernet has the note "Wireless devices may not be able to reach this address." Without any address the application offers its own (D19): `http://<address>:<port>` and the value of `relative`. For a used or expired link the dialog shows no link and no QR code but "This link has been used." or "This link has expired." | `unit/addresses.test.ts`, `e2e/quickshare.test.ts` |
| C64 | S7 | Remove asks "Remove N links?" with "Nobody can start a new download with them. Downloads that are already running are not stopped." Success: "Link removed". | `e2e/quickshare.test.ts` |

An address that is both wireless and ethernet for the daemon is offered once, as wireless. The size of a folder is calculated by the daemon for every answer; a large folder makes the list slow, not wrong.

## Behaviour: daemon

| # | Stage | Requirement | Check |
|---|---|---|---|
| C70 | S2 | Start: `architecture.md`, A60 to A64. The button is only on the state screens. | `e2e/start.test.ts` |
| C71 | S2 | The information table contains every key of `systemInfo`, `configuration` and `interfaces`. The version of the application is shown below it. | `e2e/daemon-screen.test.ts` |
| C72 | S2 | "Stop…" asks if something would be lost (the lists of A73, the question in `ui.md`, "Questions of the system"), for an attached daemon too, and then does A69. | `e2e/daemon-screen.test.ts` |
| C73 | S2 | "Reset caches": "The caches of the daemon are empty. It reads its files again." | `e2e/daemon-screen.test.ts` |
| C74 | S2 | "Clean up now": "Expired access keys and stale sessions are removed." | `e2e/daemon-screen.test.ts` |
| C75 | S2 | "Ping" on the screen Daemon calls `GET /api/daemon/ping`: "The daemon answered in 3 ms". `dropf` uses this request only inside `start`. | `e2e/daemon-screen.test.ts` |

## Out of scope

Commands that `dropf` does not have, for example pausing a download, changing the lifetime of a link, sharing a folder with peers, or giving a peer a name.

## Where it is in the code

Lines refer to commit `12abe471`. `daemon` stands for `dropfile-daemon/src/main/java/com/evolution/dropfiledaemon`, `store` for `dropfile-store/src/main/java/com/evolution/dropfile/store`, `cli` for
`dropfile-cli/src/main/java/com/evolution/dropfilecli`, `dto` for `dropfile-common/src/main/java/com/evolution/dropfile/common/dto`.

| Fact | Where |
|---|---|
| Groups and aliases | `cli/command/RootCommand.java:17-28`, `cli/command/connections/ConnectionsCommand.java:14-34`, `cli/command/quickshare/QuickShareCommand.java:8-20`, `cli/command/daemon/DaemonCommand.java:8-21` |
| Global options | `cli/command/DropFileCliCommandLineRunner.java:99-147`, `cli/command/LiveExecutionStrategy.java:17-67` |
| Confirmation | `cli/command/AbstractCommandHttpHandler.java:78-91,164-181` and the 11 commands with `confirmable()` of C3 |
| Texts of a batch | `cli/command/AbstractApiBatchOperationResultCommandHttpHandler.java:15-36` |
| Endpoints | `daemon/controller/api/`, the nine classes `Api*RestController` |
| F10 prefixes | `store/framework/KeyValueStore.java:113-118` |
| F11 current connection | `daemon/facade/ApiConnectionsBrowseFacade.java:33-51,73-104`, `daemon/handshake/store/api/HandshakeTrustedOutStore.java:63-68` |
| F12 checksum under the lock | `daemon/facade/ApiConnectionsShareFacade.java:63-84`, `store/framework/file/FileKeyValueStore.java:50-106`, `store/framework/file/CacheableFileKeyValueStore.java:21-42` |
| F13 size of a body | `daemon/security/WatchdogRequestBodyLimiterFilter.java:31-34`, `dropfile-daemon/src/main/resources/application.properties:49` |
| F14 names of interfaces | `daemon/service/InetLocalAddressService.java:118-160` |
| Connect, reconnect, disconnect | `cli/command/connections/ConnectCommand.java:34-62`, `daemon/facade/ApiHandshakeFacade.java:68-79,355-389,412-471` |
| Address without a scheme | `dropfile-common/src/main/java/com/evolution/dropfile/common/CommonUtils.java:117-122` |
| Revoke | `daemon/handshake/HandshakeFacade.java:344-354`, `daemon/tunnel/framework/server/DefaultTunnelDispatcher.java:66-73` |
| Format of an access key, one use, 10 minutes | `dropfile-common/src/main/java/com/evolution/dropfile/common/CommonUtils.java:24,61-63`, `daemon/handshake/HandshakeFacade.java:64-73` |
| Commands of an access key | `daemon/facade/ApiConnectionsAccessFacade.java:94-131`, `cli/command/connections/access/AccessShowCommand.java:36-60` |
| Discovery lists only trusted-out peers | `daemon/discovery/DiscoveryMulticastListener.java:74-83` |
| Download: errors, 10 at a time | `daemon/download/FileDownloadOrchestrator.java:73-80,363-382`, `dropfile-daemon/src/main/resources/application.properties:22` |
| Download: file name | `daemon/service/SafePathResolverHelper.java:28-58` |
| Download: list, limit, progress | `daemon/facade/ApiDownloadFacade.java:27-117`, `cli/command/connections/download/DownloadLsCommand.java:23-67` |
| Kill deletes files | `daemon/download/FileDownloadOrchestrator.java:204-288` |
| Share: only files, timeout | `daemon/facade/ApiConnectionsShareFacade.java:49-87,137-139`, `daemon/service/SafePathResolverHelper.java:133-151`, `cli/command/connections/share/ShareAddCommand.java:22-47` |
| Protected folders | `daemon/service/SafePathResolverHelper.java:60-66,89-119` |
| Quickshare: files and folders, password, 10 minutes | `daemon/facade/ApiQuickShareFacade.java:36,46-110` |
| Quickshare: used links stay | `daemon/controller/server/ServerQuickShareRestController.java:45-64`, `daemon/facade/ApiQuickShareFacade.java:112-115` |
| Quickshare: order of the links, warning | `cli/command/quickshare/QuickShareShowCommand.java:79-126` |
| Data types | `dto/` |

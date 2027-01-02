# Spec: DropFile desktop, user interface

Status: planned (2026-12-31). Implemented through stage: 0 of 9. Requirements, files and names of a later stage are not in the repository yet.

The window, the screens, the table, dialogs, forms, the tray and notifications. What an action sends to the daemon, and what its messages say, is in [`commands.md`](commands.md);
the types and `Backend` are in [`architecture.md`](architecture.md). Stage tags and marks are explained in [`README.md`](README.md).

## Context

The CLI prints a table or JSON, asks for ids on the command line and forgets everything between two commands. A window keeps its state: the user picks a row instead of typing an id, the list changes while the user
looks at it, and a wrong click can hit a hundred rows. Most requirements below come from these three differences.

## Decisions

### D11. Navigation

| Option | For | Against |
|---|---|---|
| **A list on the left, grouped as in the CLI** | All ten screens are visible at once and have a fixed place | Takes 200 px |
| Tabs at the top | No side column | Ten tabs do not fit |
| One start page with tiles | Friendly for a new user | One more click for every action |

**Chosen: the list.** Groups and names follow the CLI, so its documentation stays usable.

### D12. Files and folders

A system dialog on Windows and Linux selects either files or folders, never both **[D]**. **Chosen:** two buttons, "…a file" and "…a folder", where both are allowed (quickshare), and one button where only files are
(share). Drag and drop accepts both kinds at once, and the dialog that follows says which ones cannot be used.

### D13. Current row and marked rows

One selection for both "show me this" and "do this to these" is easy to build and dangerous: a click to read the details would change what "Remove" removes. **Chosen:** two things. The **current row** is the one the user looks
at; there is at most one. **Marks** are check boxes for actions on several rows.

### D14. Dialogs

**Chosen:** dialogs inside the page (the HTML element `<dialog>`), because they have to list names, results and QR codes. The system's own message box is used only where the page may be missing: closing and quitting,
start without a sandbox, a crashed page.

### D15. One row per peer

The daemon returns one trusted-out entry per address, so a peer with three addresses appears three times, although disconnecting removes all of them. **Chosen:** the application groups them, one row per fingerprint, addresses in the details.

## Words

- **Target rows**: the marked rows if there are any, otherwise the current row. Every row action works on the target rows and shows their number in its button when there is more than one: "Remove… (3)".
- **Daemon text**: every string in an answer or an error message of the daemon. File names, aliases and addresses in it can come from a peer.

## Requirements

The last column names the test file under `desktop/test/`, or the manual check `M…` in `implementation-plan.md`.

### General

| # | Stage | Requirement | Check |
|---|---|---|---|
| U1 | S2 | The window has the title "DropFile", a first size of 1100×720 and a minimum of 860×560. Position and size are saved when it is closed or hidden. They are used at the next start if at least 100×100 pixels of the window would be on a connected screen. | `unit/settings.test.ts`, `e2e/start.test.ts` |
| U2 | S2 | The window is divided as in "Shell" below. All texts are English. | `e2e/start.test.ts` |
| U3 | S2 | The navigation shows the entries of the table "Screens" in this order. A screen that is not built yet has no entry. The open one has `aria-current="page"`. After a start the first entry is open. | `e2e/start.test.ts` |
| U4 | S3 | Daemon text is rendered with the component `PlainText`: as text inside `<bdi>`, with the control characters U+0000–U+001F and U+007F–U+009F and the characters U+061C, U+200E, U+200F, U+2028–U+202E, U+2066–U+2069 and U+FEFF replaced by their code, for example `‹U+202E›`. So a name cannot turn the text after it around or hide its ending. The same replacement is used in `title` attributes. "Copy" copies the original value. | `unit/format.test.ts`, `e2e/table.test.ts` |
| U5 | S3 | Times are shown in local time as `YYYY-MM-DD HH:mm:ss`, in the details also as the ISO value of the daemon. A fingerprint and an access key id are cut to the first 12 characters and `…` in tables, and shown in full in the details. Sizes are shown as the daemon sends them; speeds get `/s`. | `unit/format.test.ts` |
| U6 | S3 | A value that does not fit into its cell ends with `…` and is complete in the `title` of the cell and in the details. | `e2e/table.test.ts` |
| U7 | S4 | While an operation runs, its button is disabled and shows what happens ("Connecting…"). A second click or a repeated Enter does not start it again. | `e2e/connections.test.ts` |
| U8 | S4 | Access keys and quickshare passwords are shown as `••••••••` with the buttons "Show" and "Copy". A shown value is hidden again after 30 seconds and when its dialog or details close. | `e2e/access.test.ts`, `e2e/quickshare.test.ts` (from S7) |
| U9 | S3 | Sorting, filter and the switch for auto refresh of a screen are kept until the window is closed. Marks and the current row are cleared when the user leaves the screen. | `e2e/table.test.ts` |

### States of the daemon

| # | Stage | Requirement | Check |
|---|---|---|---|
| U10 | S2 | While the state of the daemon is not `running`, the area right of the navigation shows the state screen, and the navigation entries are disabled. | `e2e/start.test.ts` |
| U11 | S2 | `starting`: "Starting the daemon…", after 10 seconds also "The first start after an installation can take up to a minute." `stopping`: "Stopping the daemon…". | `e2e/start.test.ts` |
| U12 | S2 | `failed`: the layout "The daemon did not start" below, with the message of the failure and the last output of the daemon in a scrollable area. Buttons: "Try again", "Open log folder", "Open configuration folder", "Copy details", and for the codes `port-in-use` and `configuration` also "Use another port…". "Copy details" copies code, message and output. | `e2e/start.test.ts` |
| U13 | S2 | `stopped`: "The daemon is stopped." or, for the reason `outside`, "The daemon was stopped outside this window.", with the button "Start". | `e2e/start.test.ts` |
| U14 | S2 | `running` with `responsive: false`: a banner above the screen, "The daemon is busy and does not answer. Waiting for it…". The screen keeps its data. The banner disappears by itself. | `e2e/start.test.ts` |
| U15 | S2 | `running` with `restartedAfterCrash: true`: a banner, "The daemon stopped unexpectedly and was started again. Access keys, quickshare links and sessions of the previous run are gone.", with "Open log folder" and "Close". | `e2e/start.test.ts` |
| U16 | S2 | At the bottom of the navigation: a coloured dot and one of "Running, port N", "Running outside, port N" (attached), "Busy", "Starting", "Stopping", "Stopped", "Failed". | `e2e/start.test.ts` |
| U17 | S2 | "Use another port…" opens a form with a number field for 1024 to 65535, filled with the present port plus one (with 18181 if the present one is 65535 or not a port), the text "Peers that connect to this computer by its address need the new port. Change firewall rules and tunnels too." and the button "Use this port". A port that is taken is reported at the field. | `e2e/daemon-screen.test.ts` |

### Table

| # | Stage | Requirement | Check |
|---|---|---|---|
| U20 | S3 | All tables are the component `DataTable`. Its logic (filter, sort, marks, range, visible part) is in `table-model.ts`, without React. | `unit/table-model.test.ts` |
| U21 | S3 | A row is identified by its id, never by its position; its element has the id in `data-row-id`. The current row, the marks and the scroll position stay with their rows when the data is refreshed, sorted or filtered. When a row is gone from the data, its mark is removed, and if it was the current row, there is no current row. | `unit/table-model.test.ts`, `e2e/table.test.ts` |
| U22 | S3 | A click or an arrow key makes a row the current one, and the details panel shows it. Escape, or "Close" in the panel, clears the current row. A row hidden by the filter can stay the current one. | `e2e/table.test.ts` |
| U23 | S3 | Where an action works on several rows, each row has a check box. Space marks the current row. Shift with a click or an arrow key marks the range from the last marked row, in the visible order. The check box in the header marks all rows that pass the filter, or clears their marks if all of them are marked. Ctrl+A marks them. | `unit/table-model.test.ts`, `e2e/table.test.ts` |
| U24 | S3 | While rows are marked, a line above the table says "3 marked", or "3 marked, 1 hidden by the filter", with "Clear marks". | `e2e/table.test.ts` |
| U25 | S3 | A click on a column title sorts by it, a second click turns the order around. The column shows an arrow and has `aria-sort`. Sizes, speeds, progress and times are compared by value, not as text: `900.00KB` comes before `1.25MB`. Rows that compare equal are ordered by id. Text is compared with one shared `Intl.Collator` with `numeric: true`. | `unit/table-model.test.ts`, `unit/format.test.ts` |
| U26 | S3 | The filter field above the table keeps rows that contain the text in any visible column, without regard to case. The line next to it says "12 of 340". Escape in the field clears it. | `unit/table-model.test.ts`, `e2e/table.test.ts` |
| U27 | S3 | The column titles stay visible while the rows scroll. | `e2e/table.test.ts` |
| U28 | S3 | The details panel under the table lists every field of the entry under the names given in "Screens", each with "Copy". | `e2e/table.test.ts` |
| U29 | S3 | Instead of rows the table shows one of: "Loading…" (first load); the empty text of the screen with its button; "No row matches the filter." with "Clear filter"; the error of the first load with "Try again" and "Show details". | `e2e/table.test.ts` |
| U30 | S3 | With 10,000 rows: at most 100 rows are in the document, the answer to a key in the filter field and to a click on a column title appears within 500 ms, and a scroll step within 100 ms. Rows are 32 px high; the component renders the visible ones and 10 more on each side. | `e2e/table.test.ts` |
| U31 | S4 | Enter and a double click run the main action of the row (table "Screens"). Without one they do nothing more than make it the current row. | `e2e/access.test.ts` |
| U32 | S4 | A button that needs target rows is disabled while there are none. A button that works on one row is disabled when there are several target rows. | `e2e/connections.test.ts` |

### Dialogs and results

| # | Stage | Requirement | Check |
|---|---|---|---|
| U40 | S4 | Every operation that asks in `dropf` (`commands.md`, C3) asks first, with the component `ConfirmDialog`: a question that names the action and the number, the consequence, and the buttons "No" and "Yes, …" with the verb. "No" has the focus. Enter on it, Escape and closing the dialog do nothing. | `e2e/confirm.test.ts` |
| U41 | S4 | The dialog lists the names of the first 10 target rows, then "and 27 more". If marked rows are hidden by the filter, it says "5 of them are hidden by the filter". | `e2e/confirm.test.ts` |
| U42 | S4 | What is confirmed is the list of ids at the moment the dialog opened. A refresh behind it changes neither the list nor the action. | `e2e/confirm.test.ts` |
| U43 | S4 | "All" actions are separate buttons at the right end of the toolbar, apart from the others. Their question gives the number of all entries of the last refresh and says "This also removes entries that the filter hides and entries added since the last refresh." | `e2e/confirm.test.ts` |
| U44 | S4 | After an action on several rows, `ResultDialog` lists each name with its result: "Disconnected", "Access revoked", "Removed" or "Killed" for the action, "Was already gone" (C5), or the error. After an action on one row, a message says it. | `e2e/confirm.test.ts` |
| U45 | S4 | A dialog keeps the focus inside, makes the rest of the window inert, and gives the focus back to the element that opened it. Escape closes it, except while an operation of several steps runs (U95). | `e2e/confirm.test.ts` |

### Forms, errors, messages

| # | Stage | Requirement | Check |
|---|---|---|---|
| U50 | S4 | A form is checked when it is sent. Each wrong field shows its error under it, and the first one gets the focus. The values stay in the form after an error of the daemon, too. Enter in a field sends the form. | `e2e/connections.test.ts` |
| U51 | S4 | Secrets are entered in a field of the type `password` with `autocomplete="off"` and a "Show" button. The value is kept only in the state of the open form. | `e2e/connections.test.ts` |
| U52 | S4 | Closing a form while its request runs does not stop the request. Its result then appears as a message. | `e2e/connections.test.ts` |
| U55 | S2 | An error shows `message`, and with "Show details" also `details`: method, path, status, duration and the answer of the daemon. Both can be copied. | `e2e/daemon-screen.test.ts` |
| U56 | S2 | Messages appear at the lower right. A success disappears after 5 seconds and has `role="status"`. An error stays until it is closed and has `role="alert"`. At most 5 are visible; the oldest success goes first. | `e2e/daemon-screen.test.ts` |

### Auto refresh

| # | Stage | Requirement | Check |
|---|---|---|---|
| U60 | S3 | The switch "Auto refresh" is on when a screen is opened for the first time. The period is the one in "Screens". The next request starts one period after the previous one has ended, so slow answers never pile up. | `unit/list-poller.test.ts` |
| U61 | S3 | Nothing is requested while the window is hidden or minimized; the page learns it from `document.visibilityState` **[D]**. When it becomes visible again, the open screen is refreshed at once. | `unit/list-poller.test.ts` |
| U62 | S3 | "Refresh", F5 and Ctrl+R refresh at once. After each change made in the window the screen is refreshed at once. | `unit/list-poller.test.ts`, `e2e/table.test.ts` |
| U63 | S3 | A failed refresh keeps the old rows, shows the banner "Not refreshed since 12:03:11: …" with "Show details", and auto refresh goes on. The next success removes the banner. | `unit/list-poller.test.ts`, `e2e/table.test.ts` |

### Screens

| # | Stage | Requirement | Check |
|---|---|---|---|
| U70 | S3 | Trusted out, Trusted in, Discovery, Traffic and Share have the columns, first sorting, period, texts and details of their sections below. A button appears in the stage of its command. | `e2e/table.test.ts` |
| U71 | S4 | The connection strip and the screen Access keys, as below. | `e2e/connections.test.ts`, `e2e/access.test.ts` |
| U72 | S6 | The screens Browse and Downloads, as below. | `e2e/browse.test.ts`, `e2e/downloads.test.ts` |
| U73 | S7 | The screen Quickshare, as below. | `e2e/quickshare.test.ts` |
| U74 | S2 | The screen Daemon, as below. | `e2e/daemon-screen.test.ts` |
| U75 | S4 | A QR code is drawn by `QrCode` as one SVG `<path>`, black on white in both themes, with a margin of 4 modules and at least 240×240 px. Its text is shown next to it with "Copy". | `unit/qr-path.test.ts`, M4.3 |

### Choosing files

| # | Stage | Requirement | Check |
|---|---|---|---|
| U90 | S5 | "Add files…" and "Share a file…" open the system dialog for files, "Share a folder…" the one for folders, each with multiple selection. The dialog starts in the folder used last. Nothing is shared by choosing. | `e2e/share.test.ts`, `e2e/quickshare.test.ts` (from S7) |
| U91 | S5 | Files can be dropped anywhere on the window. While they are dragged over it, an overlay says what will happen: on Share "Share with connected peers…", on Quickshare "Create quickshare links…", elsewhere (from S8) "Drop to choose what to do". Until S8 a drop on another screen does nothing. A drop never opens the file in the window. | `e2e/share.test.ts`, M5.2 |
| U92 | S5 | After choosing or dropping, the form of the screen lists every path in absolute form with its kind and size. Each can be taken off the list. Nothing is sent before the user confirms the form. | `e2e/share.test.ts` |
| U93 | S5 | Paths that cannot be used are listed separately with the reason. Folders on Share: "Only files can be shared with peers." with the button "Create quickshare links for the folders…" (from S7). | `e2e/share.test.ts` |
| U94 | S5 | Several files are processed one after another in the order of the list. The dialog shows the state of each: "Waiting", the running step, "Done", or the error. One failure does not stop the others. | `unit/run-one-by-one.test.ts`, `e2e/share.test.ts` |
| U95 | S5 | While files are processed, the dialog has "Stop after this file". The remaining ones then say "Not started". Afterwards it has "Try the failed ones again", if there are any, and "Close". | `unit/run-one-by-one.test.ts`, `e2e/share.test.ts` |
| U96 | S8 | A drop on another screen opens a dialog with the list of U92 and three buttons: "Share with peers…" (disabled when there are only folders), "Create quickshare links…" and "Cancel", which has the focus. | `e2e/drop.test.ts` |

### Tray

| # | Stage | Requirement | Check |
|---|---|---|---|
| U100 | S8 | The tray icon has three pictures: running, stopped (also starting and stopping) and problem (failed or busy). The tooltip is "DropFile: " and the text of U16. | `unit/tray-menu.test.ts`, M8.1 |
| U101 | S8 | The menu is, in this order: the state as a disabled line; "Open DropFile"; "Quickshare a file…"; "Quickshare a folder…"; "Downloads"; "Start daemon" or "Stop daemon"; "Quit". Entries that need the daemon are disabled while it is not running. | `unit/tray-menu.test.ts` |
| U102 | S8 | "Quickshare a file…" shows the window, opens the screen Quickshare and then the system dialog. "Downloads" shows the window with this screen. | `e2e/drop.test.ts`, M8.1 |
| U103 | S8 | On Windows a click on the icon shows the window. On Linux a click does what the desktop defines, usually it opens the menu; "Open DropFile" is always there. | M8.1 |
| U104 | S8 | Everything in the tray menu can also be done in the window, because a Linux desktop may show no tray and Electron cannot tell **[D]**. On Linux the question of A72 has the sentence about the missing icon ("Questions of the system"). | `e2e/close-and-quit.test.ts` |

### Notifications

| # | Stage | Requirement | Check |
|---|---|---|---|
| U105 | S6 | One finished download: title "Download finished" or "Download failed", body the file name. More than three at once: title "Downloads finished", body "5 finished, 1 failed". Two or three give one notification each. When they are shown and how the name is cleaned: `architecture.md`, A83 and A84. | `unit/download-watcher.test.ts` |
| U106 | S6 | A click shows the window with the screen Downloads. After a single notification its row is the current one. | `e2e/downloads.test.ts` |

### Keyboard, theme, accessibility

| # | Stage | Requirement | Check |
|---|---|---|---|
| U110 | S3 | All actions can be reached with Tab, the arrow keys, Enter and Space, and the shortcuts of the table "Keyboard" work. A visible outline marks the focus. | `e2e/keyboard.test.ts` |
| U111 | S3 | The table has `role="grid"`, `aria-rowcount` with the number of rows that pass the filter, `aria-multiselectable`, rows with `aria-rowindex` and `aria-selected` for the mark, and `aria-activedescendant` for the current row. The focus stays on the grid itself, so it is not lost when rows are replaced. | `e2e/keyboard.test.ts` |
| U112 | S3 | The colours follow the system through `prefers-color-scheme` and change while the application runs. They are the tokens of the table "Colours". A test computes the contrast of every pair listed there: at least 4.5 for text, 3 for borders. | `unit/theme.test.ts`, `e2e/keyboard.test.ts` |
| U113 | S3 | No state is shown by colour alone: marks have a check box, states and errors have a text. | review, M3.2 |
| U114 | S3 | Motion is limited to the progress bar, and `prefers-reduced-motion` stops it. | review |

## Shell

```
┌ DropFile ────────────────────────────────────────────────────────────────────────────────────────┐
│ CONNECTIONS     │ Connected to 3fa9c21b7e04…  http://192.168.1.20:18181   Session active         │  connection strip
│ ▸ Trusted out   │                                          [Ping]  [Reconnect]  [Disconnect…]    │
│   Trusted in    ├────────────────────────────────────────────────────────────────────────────────┤
│   Access keys   │ Trusted out                                       [Refresh]  [✓] Auto refresh  │  title of the screen
│   Discovery     │ [Connect…] [Make current] [Ping] [Disconnect… (2)]            [Disconnect all…] │  toolbar
│   Browse        │ Filter [ 192.168          ]  2 of 7        2 marked, 1 hidden by the filter [Clear marks]
│   Downloads     │ ┌──┬─────────┬────────────────┬──────────────────────────────┬────────────────┐ │
│   Share         │ │☐ │ Current │ Peer           │ Address                      │ Last seen    ▼ │ │  sticky titles
│   Traffic       │ │☑ │ ●       │ 3fa9c21b7e04…  │ http://192.168.1.20:18181 +2 │ 2026-12-31 …   │ │
│ QUICKSHARE      │ │☐ │         │ 91bb03ffd2a1…  │ http://192.168.1.31:18181    │ 2026-12-30 …   │ │
│   Quickshare    │ └──┴─────────┴────────────────┴──────────────────────────────┴────────────────┘ │
│ DAEMON          │ ┌ Details ────────────────────────────────────────────────────────── [Close] ┐ │
│   Daemon        │ │ Fingerprint        3fa9c21b7e04d5…                                  [Copy] │ │
│                 │ │ Node fingerprint   77e1c0…                                          [Copy] │ │
│ ● Running,      │ └────────────────────────────────────────────────────────────────────────────┘ │
│   port 18181    │                                               ┌ ✓ Disconnected from 91bb… [×] ┐│  messages
└─────────────────┴────────────────────────────────────────────────────────────────────────────────┘
```

From S4 the strip is there on every screen while the daemon runs. Without a connection it says "Not connected" with "Connect…". The address is cut in the middle of the window's width, the buttons never move out of view.

## Screens

| Group | Entry | `ScreenId` | Row id | Period | First sorting | Main action | Check boxes |
|---|---|---|---|---|---|---|---|
| Connections | Trusted out | `trusted-out` | `remoteFp` | 5 s | Last seen, newest first | none | yes |
| | Trusted in | `trusted-in` | `remoteFp` | 5 s | Updated, newest first | none | yes |
| | Access keys | `access` | `id` | 5 s | Created, newest first | Show… | yes |
| | Discovery | `discovery` | `fingerprint` | 5 s | Node | none | no |
| | Browse | `browse` | `id` | none | Name | Download… | yes |
| | Downloads | `downloads` | `operation` | 1 s | Created, newest first | Show in folder | yes |
| | Share | `shares` | `id` | 10 s | Created, newest first | none | yes |
| | Traffic | `traffic` | `fingerprint` | 1 s | Peer | none | no |
| Quickshare | Quickshare | `quickshare` | `id` | 15 s | Created, newest first | Show… | yes |
| Daemon | Daemon | `daemon` | name of the value | 5 s | Name | none | no |

Browse has no auto refresh, because every request goes to the other machine. The periods of Share and Quickshare are longer because the daemon checks files on the disk for every request, and for a quickshare folder it adds up the sizes of the whole tree.

### Trusted out

Rows are the answers of the daemon grouped by `remoteFp` (D15). The address in the row is the one with the newest `lastSeen`; "+2" counts the others.

- Columns: Current (`●` for the current connection), Peer (`remoteFp`), Address, Last seen, Session ("active" when `sessionId` is not `null`, otherwise "none").
- Buttons: "Connect…", "Make current" (one row), "Ping" (one row), "Disconnect…", "Disconnect all…".
- Name in dialogs: short fingerprint and address.
- Details: Fingerprint (`remoteFp`), Node fingerprint (`remoteNodeFp`), Own fingerprint (`currentFp`), Session (`sessionId`), Addresses (each with its last seen), Created, Connected (`updated`), Renewed automatically (`system`).
- Empty: "This computer is not connected to any peer. Ask the other side for an access key, then choose Connect…"

### Trusted in

- Columns: Peer (`remoteFp`), Session, Created, Updated.
- Buttons: "Revoke…", "Revoke all…".
- Name in dialogs: short fingerprint. Details: Fingerprint, Own fingerprint (`currentFp`), Session, Created, Updated.
- Empty: "No other machine may connect to this one. Create an access key and give it to the other side." with "Access keys".

### Access keys

- Columns: Id, Expires in (`9:41`, counted down every second from `expiredAt`; "Expired" at zero), Created.
- Buttons: "Generate", "Show…" (one row), "Remove…", "Remove all…".
- Name in dialogs: "key created at" and the time. Details: Id, Key (secret), Expires, Created.
- Empty: "No access keys. A key lets one other machine connect to this one. It works once and for 10 minutes."

"Generate" opens this dialog at once, "Show…" opens it for an existing key:

```
┌ Access key ─────────────────────────────────────────────────────────────┐
│ Key        ••••••••            [Show] [Copy]          Expires in 9:41    │
│ Give the key to the other side over a channel you trust. Whoever has it  │
│ can connect to this computer. It works once.                             │
│                                                                          │
│ On the other machine, in DropFile: Connect…, with this address           │
│   ( ) http://192.168.1.8:18181    (•) https://my-tunnel.example  [Copy]  │
│ Or on the command line:                                                  │
│   dropf connections connect https://my-tunnel.example --secret   [Copy]  │
│  ▄▄▄▄▄▄▄  QR code of this command                                        │
│                                                                 [Close]  │
└──────────────────────────────────────────────────────────────────────────┘
```

The addresses come from the commands of the daemon (`commands.md`, C22). The first one is selected.

### Discovery

The daemon lists only machines it is already connected to (trusted out), when they announce themselves in the local network.

- Columns: Node (`fingerprint`), Peer (short `remoteFp` of the trusted-out peer with this `remoteNodeFp`, the most recently connected one if there are several), Addresses (joined with a comma), Announced (`created`).
- Buttons: "Reconnect" (one row; disabled without a peer).
- Details: Node fingerprint, Peer, each address, Announced.
- Empty: "None of your peers has announced itself in the local network. To connect to a new machine, use Connect… on Trusted out."

### Browse

Above the table: "Files of 3fa9c21b7e04… at http://192.168.1.20:18181, loaded at 12:03:11".

- Columns: Name (`alias`), Size, Shared since (`created`).
- Buttons: "Download…".
- Name in dialogs: alias. Details: Name, Size, Id, Peer (`fingerprint`), Shared since.
- Empty: "This peer shares no files." Without a connection, instead of the table: "Not connected. Connect to a peer to see its files." with "Connect…".
- When the current connection changes, the rows are removed and the list is loaded again.

### Downloads

Next to the filter: "Status" ("All", "Downloading", "Completed", "Stopped", "Error", "Interrupted") and "At most … per status" (empty or 1 to 100000).

- Columns: File (last part of `file`), Status, Progress (a bar and the text of the daemon), Speed (empty without one), Peer (`fingerprint`), Created.
- Buttons: "Show in folder" (one row, only `COMPLETED` with `accessible`), "Kill…", "Kill all…".
- Status is the word of the field "Status". A row with `accessible: false` that is not `DOWNLOADING` says "Completed, file is gone" (and the same for the other states), and above the table stands "2 files no longer exist".
- `DOWNLOADING` at 100% says "Checking", because the daemon still compares the checksum then.
- Name in dialogs: last part of `file`. Details: File (complete path), Status, Progress, Speed, Peer, File id, Operation, Created, Updated.
- Empty: "No downloads. Files you download from a peer appear here." with "Browse".

### Share

- Columns: Name (`alias`), Size, Path (`resourcePath`), State ("Shared", or "Missing or changed" when `accessible` is `false`), Added (`created`).
- Buttons: "Add files…", "Remove…", "Remove all…".
- When entries are not accessible, above the table: "2 files do not exist any more or have changed since they were added. Peers cannot download them. Remove them and add them again."
- Name in dialogs: alias. Details: Name, Path, Real path (`resourceRealPath`), Size, SHA-256 (`hash`), State, Id, Added.
- Empty: "Nothing is shared. Files you add here can be downloaded by every machine in Trusted in." with "Add files…".

"Add files…" and a drop lead through three steps in one dialog:

```
┌ Share files with peers ──────────────────────────────────────────────────┐
│ Every machine in Trusted in can download these files.                    │
│ File                                        Size       Name for peers    │
│ D:\Reports\2026\report.pdf                  1.25MB     [report.pdf    ] × │
│ D:\Photos\cat.jpg                           715B       [cat.jpg       ] × │
│ Cannot be used:  D:\Photos\Summer   Only files can be shared with peers. │
│                  [Create quickshare links for the folders…]              │
│ Time limit per file, in seconds  [      ]  empty: 120                    │
│                                                    [Cancel] [Continue…]  │
└──────────────────────────────────────────────────────────────────────────┘
┌ Share 2 files? ──────────────────────────────────────────────────────────┐
│ DropFile reads each file completely to calculate its SHA-256 checksum.   │
│ Do not let the computer sleep until this has finished.                   │
│   report.pdf                                                             │
│   cat.jpg                                                                │
│                                                      [No] [Yes, share]   │
└──────────────────────────────────────────────────────────────────────────┘
┌ Sharing 2 files ─────────────────────────────────────────────────────────┐
│ ✓ report.pdf    Done                                                     │
│ … cat.jpg       Calculating the checksum                                 │
│                                                  [Stop after this file]  │
└──────────────────────────────────────────────────────────────────────────┘
```

### Traffic

- Columns: Peer, Download (`download` with `/s`), Upload (`upload` with `/s`), Downloaded (`totalDownload`), Uploaded (`totalUpload`). Entries with the same fingerprint are shown once.
- No buttons. Details: Fingerprint and the four values.
- Empty: "No traffic since the daemon was started."

### Quickshare

- Columns: Name (last part of `resourcePath`), Kind ("File", "Folder"), Size, Password ("yes", "no"), Use ("once", "many times"), State, Created.
- State: "Expired" when the time in `expiredAt` has passed, else "Used" when `expired` is `true`, else the remaining time (`9:41`), counted down every second.
- Buttons: "Share a file…", "Share a folder…", "Show…" (one row), "Remove…", "Remove all…".
- Name in dialogs: name. Details: Path (`resourcePath`), Real path, Size, Password (secret), every link, Id, Use, State, Expires, Created, Updated.
- Empty: "No links. A quickshare link lets any device download a file or a folder with a browser, for 10 minutes." with both share buttons.

```
┌ Quickshare ──────────────────────────────────────────────────────────────┐
│ D:\Photos\cat.jpg                                   File     715B      ×  │
│ D:\Photos\Summer                                    Folder             ×  │
│ Each entry gets its own link. A link works for 10 minutes.               │
│ [✓] Protect with a password                                              │
│       (•) Generate one    ( ) Use this one [••••••••        ] [Show]     │
│ [✓] Link works once                                                      │
│       A link preview in a messenger or a virus scanner counts as a use.  │
│                                                  [Cancel] [Create links]  │
└──────────────────────────────────────────────────────────────────────────┘
┌ Link for cat.jpg ────────────────────────────────────────────────────────┐
│ Address  (•) Wireless 192.168.1.8   ( ) Ethernet 172.20.0.1              │
│  ▄▄▄▄▄▄▄   http://192.168.1.8:18181/s/qs/f3k9x2m7q1ab            [Copy]  │
│  ▀▀▀▀▀▀▀   Password  ••••••••                             [Show] [Copy]  │
│            Works once. Expires in 9:41                                   │
│            Send the password another way than the link.                  │
│                                                                 [Close]  │
└──────────────────────────────────────────────────────────────────────────┘
```

Without the check mark at "Protect with a password" the form says: "Everyone with the link can read the files. The link uses plain HTTP unless its address starts with https." The password field is then disabled.

### Daemon

```
┌ Daemon ──────────────────────────────────────────────────────────────────┐
│ ● Running, port 18181, started by this application                       │
│ [Stop…] [Ping] [Reset caches] [Clean up now]                 [Quit DropFile] │
│ Port              18181                                        [Change…] │
│ Downloads folder  C:\Users\me\Downloads\DropFile   [Open] [Change…]      │
│ When the window is closed   (•) ask  ( ) keep running  ( ) quit          │
│ Configuration folder  C:\Users\me\AppData\Local\DropFile\conf   [Open]   │
│ Log folder            C:\Users\me\AppData\Local\DropFile\logs   [Open]   │
│ Command line          C:\…\resources\dropfile\bin\dropf.cmd     [Copy]   │
│ ──────────────────────────────────────────────────────────────────────── │
│ Information   Filter [            ]                                      │
│ Group          Name                    Value                             │
│ System         java.version            25.0.3                            │
│ Configuration  serverPort              18181                             │
│ Interfaces     eth0 / address          192.168.1.8                       │
└──────────────────────────────────────────────────────────────────────────┘
```

- The information table is a `DataTable` with the columns Group, Name and Value and the row id "group / name". For interfaces the name is the interface, the number of the entry if there are several, and the key. In S2 it is a plain table without a filter; S3 puts the component in its place.
- "When the window is closed" appears in S8. "Command line" is missing when `cliPath` is `null`.
- After "Change…" of the downloads folder: "The new folder is used after the next start of the daemon." with "Restart now": `daemon.shutdown`, then `daemon.start` if the state is `stopped` (the user can cancel the question). For an attached daemon the button is missing.
- At the bottom: "DropFile 1.40.0" with the version of the application.

### The daemon did not start

```
┌──────────────────────────────────────────────────────────────────────────┐
│ The daemon did not start                                                 │
│ Port 18181 is used by another program. It may be another DropFile        │
│ installation.                                                            │
│ [Try again] [Use another port…] [Open log folder] [Open configuration folder] [Copy details]
│ Output of the daemon                                                     │
│ ┌──────────────────────────────────────────────────────────────────────┐ │
│ │ ***************************                                          │ │
│ │ APPLICATION FAILED TO START                                          │ │
│ └──────────────────────────────────────────────────────────────────────┘ │
└──────────────────────────────────────────────────────────────────────────┘
```

### Questions of the system

Message boxes of the operating system (`dialog.showMessageBox`), shown by the main process. The first button is the default one and also the answer to Escape and to closing the box. `noLink: true` keeps ordinary buttons on Windows.

| When | Message | Detail | Buttons |
|---|---|---|---|
| Quitting with something to lose (A73) | "Quit DropFile?" | the lines below | "Cancel", "Quit" |
| "Stop…" on the screen Daemon, "Stop daemon" in the tray (C72) | "Stop the daemon?" | the lines below | "Cancel", "Stop" |
| Another port (A76) | "Restart the daemon with port N?" | the lines below | "Cancel", "Restart" |
| Closing the window (A72) | "Keep DropFile running in the background?" | "Other computers can reach this one only while it runs." On Linux also: "If you see no DropFile icon in the panel, start DropFile again to get this window back." If something would be lost, the lines below follow, and "Quit" does not ask a second time | "Keep running", "Quit", and the check box "Remember my choice" |
| The page ended twice (A19) | "The window of DropFile stopped working twice." | "The daemon is still running." | "Reload", "Quit" |

The lines, each only if its number is above 0: "2 downloads are running. They stop and cannot be resumed." "3 quickshare links stop working." "1 access key stops working." With a number of 1 the sentence is in the singular ("1 download is running. It stops and cannot be resumed.").
If the daemon does not answer in time: "DropFile could not find out if something is running. Running downloads stop and cannot be resumed."

## Keyboard

| Keys | Action |
|---|---|
| Ctrl+1 … Ctrl+9, Ctrl+0 | The first to the tenth screen |
| F5, Ctrl+R | Refresh |
| Ctrl+F | Filter field |
| Ctrl+N | "Connect…" on Trusted out, "Generate" on Access keys, "Download…" on Browse, "Add files…" on Share, "Share a file…" on Quickshare; nothing on the other screens |
| ↑ ↓ PageUp PageDown Home End | Current row |
| Shift with ↑ ↓ | Mark the range |
| Space, Ctrl+A | Mark the current row, all rows that pass the filter |
| Enter | Main action |
| Delete | Disconnect…, Revoke…, Remove…, Kill…: opens the question, never acts directly |
| Escape | Close the dialog, clear the filter, clear the current row: the first that applies |
| Ctrl+Q | Quit |

Shortcuts do nothing while a dialog is open, except Escape. Space, Enter, Delete and Ctrl+A act on the table only while it has the focus.

## Colours

Defined as custom properties in `src/renderer/styles.css`. The page sets `color-scheme: light dark`.

| Token | Light | Dark | Use |
|---|---|---|---|
| `--background` | `#ffffff` | `#0d1117` | Screen |
| `--background-subtle` | `#f6f8fa` | `#151b23` | Navigation, titles of columns, details |
| `--background-current` | `#ddf4ff` | `#1c2f4a` | Current row |
| `--text` | `#1f2328` | `#f0f6fc` | Text |
| `--text-muted` | `#59636e` | `#9198a1` | Labels |
| `--border` | `#818b98` | `#656c76` | Fields, buttons |
| `--accent` | `#0969da` | `#58a6ff` | Main button, focus, links in the navigation |
| `--on-accent` | `#ffffff` | `#0d1117` | Text on the main button |
| `--danger` | `#cf222e` | `#ff7b72` | Errors, "Yes, remove" |
| `--on-danger` | `#ffffff` | `#0d1117` | Text on this button |
| `--success` | `#116329` | `#3fb950` | "Running", success |
| `--warning-background` | `#fff8c5` | `#332701` | Banner |
| `--warning-text` | `#633c01` | `#f2cc60` | Text of the banner |

Pairs with at least 4.5: `--text`, `--text-muted`, `--accent`, `--danger` and `--success` on each of the three backgrounds; `--on-accent` on `--accent`; `--on-danger` on `--danger`; `--warning-text` on `--warning-background`.
Pairs with at least 3: `--border` on `--background` and on `--background-subtle`.

The font is the one of the system (`system-ui`), 14 px; fingerprints, ids, keys and paths use `ui-monospace, monospace`.

## Files of the page

| File under `desktop/src/renderer/` | Content |
|---|---|
| `index.html`, `main.tsx` | One `<div id="root">`; creates the `Backend` and mounts `App` |
| `electron-backend.ts` | `createElectronBackend(): Backend` from `window.dropfile` (A3) |
| `backend-context.tsx` | `BackendProvider`, `useBackend()` |
| `App.tsx`, `Shell.tsx`, `ConnectionStrip.tsx` | Daemon state and shortcuts; navigation and messages; the strip |
| `styles.css` | Tokens and all styles |
| `format.ts` | `visibleText`, `formatTime`, `formatCountdown`, `shortFingerprint`, `lastPathPart`, `displaySize` (the format of the daemon, for chosen files), `sizeToBytes`, `progressToNumber` |
| `table-model.ts`, `list-poller.ts`, `run-one-by-one.ts`, `qr-path.ts` | Logic without React: U20 to U26, U60 to U63, U94 and U95, U75 |
| `peers.ts`, `addresses.ts` | Grouping of trusted-out rows, traffic and discovery rows (C11, C18, C19); addresses of access keys and links (C22, C63) |
| `use-list.ts` | React hook around `ListPoller` |
| `components/` | `DataTable`, `DetailsPanel`, `Dialog`, `ConfirmDialog`, `ResultDialog`, `Field`, `SecretValue`, `ErrorView`, `Messages`, `PlainText`, `QrCode`, `DropArea`, one `.tsx` file each |
| `screens/` | `StateScreen`, `TrustedOutScreen`, `TrustedInScreen`, `AccessScreen`, `DiscoveryScreen`, `BrowseScreen`, `DownloadsScreen`, `ShareScreen`, `TrafficScreen`, `QuickshareScreen`, `DaemonScreen`, and the dialogs `ConnectDialog`, `AccessKeyDialog`, `ShareDialog`, `DownloadDialog`, `QuickshareDialog`, `LinkDialog`, `PortDialog`, `DropDialog`, one `.tsx` file each |

```ts
// table-model.ts
export interface Sorting { readonly columnId: string; readonly descending: boolean }
export interface ColumnValue<Row> { readonly id: string; readonly text: (row: Row) => string; readonly sortValue?: (row: Row) => string | number }
export function visibleRows<Row>(rows: readonly Row[], columns: readonly ColumnValue<Row>[], id: (row: Row) => string, filter: string, sorting: Sorting): readonly Row[];
export function keepExistingMarks(marks: ReadonlySet<string>, ids: ReadonlySet<string>): ReadonlySet<string>;
export function toggleAll(marks: ReadonlySet<string>, visibleIds: readonly string[]): ReadonlySet<string>;
export function markRange(marks: ReadonlySet<string>, visibleIds: readonly string[], anchor: string, target: string): ReadonlySet<string>;
export function renderedRange(scrollTop: number, height: number, rowHeight: number, count: number): { readonly from: number; readonly to: number };

// list-poller.ts
export interface ListState<T> { readonly data: T | null; readonly error: AppError | null; readonly loading: boolean; readonly refreshedAt: number | null }
export class ListPoller<T> {
  constructor(options: { readonly load: () => Promise<Result<T>>; readonly periodMillis: number | null; readonly onState: (state: ListState<T>) => void });
  setVisible(visible: boolean): void;
  setAutoRefresh(on: boolean): void;
  refresh(): Promise<void>;   // a call during a request starts one more request after it
  dispose(): void;
}

// run-one-by-one.ts
export type StepState = { readonly type: 'waiting' } | { readonly type: 'running' } | { readonly type: 'done' } | { readonly type: 'failed'; readonly error: AppError } | { readonly type: 'not-started' };
export function runOneByOne<Item>(items: readonly Item[], action: (item: Item) => Promise<Result<unknown>>, onState: (index: number, state: StepState) => void, stopRequested: () => boolean): Promise<void>;

// components/DataTable.tsx
export interface TableColumn<Row> extends ColumnValue<Row> { readonly title: string; readonly width: number; readonly grow?: boolean; readonly alignEnd?: boolean; readonly render?: (row: Row) => ReactNode }
export interface DetailField { readonly name: string; readonly value: string; readonly secret?: boolean }
export interface DataTableProps<Row> {
  readonly label: string; readonly columns: readonly TableColumn<Row>[]; readonly rows: readonly Row[] | null;
  readonly rowId: (row: Row) => string; readonly details: (row: Row) => readonly DetailField[];
  readonly state: TableState; readonly onState: (state: TableState) => void;
  readonly withMarks: boolean; readonly empty: ReactNode; readonly onMainAction?: (row: Row) => void;
}
export interface TableState { readonly filter: string; readonly sorting: Sorting; readonly marks: ReadonlySet<string>; readonly currentId: string | null }
```

`DataTable` renders with `React.memo` on the rows and sorts with one `Intl.Collator('en', { numeric: true, sensitivity: 'base' })`; `localeCompare` with options took 300 to 640 ms for 10,000 rows, the shared collator 20 ms **[P]**.

## Out of scope

Languages other than English, a choice of theme inside the application, columns that the user moves or resizes, saved filters, printing, a preview of files, progress for the checksum of a shared file (the daemon does not report it).

## Rejected

- **A single list "everything DropFile does".** Shares, downloads and links have different fields and different dangerous actions.
- **Undo instead of confirmation.** The daemon deletes at once, and `kill` removes files from the disk.
- **Typing a word to confirm "all" actions.** The CLI asks for `y`; the dialog with the number, the consequence and "No" in the focus is the same step.
- **A window without a frame.** It needs its own title bar on three systems and gives nothing.

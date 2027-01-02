# Spec: TUI v2, start screen and navigation

Status: draft. Nothing in this file is implemented. Sections 3.10 to 3.14 were not discussed: Claude filled them in at the maintainer's request, and they are open to change.

The goal is comfortable navigation on a phone in Termux, with as few key combinations as possible.

`specs/tui/` is kept as it is: both specifications exist side by side, and this file does not replace it.

## 1. Layout

Three parts, from top to bottom:

1. **Commands**: a vertical list of commands, at most 4 visible rows.
2. **Output**: the result of a command, its input dialog or its confirmation, scrollable, of a fixed size.
3. **Footer**: one line that names the keys that work now.

The mock-ups fit 40 columns by 18 lines, to fit a phone. On a larger terminal the output panel takes the extra lines. Texts are English. The data in the mock-ups is invented.

## 2. Keys

The menu needs only Up, Down, Enter and Esc. Ctrl+Q quits.

| Key | Commands panel | Output panel | Input dialog |
|---|---|---|---|
| Up, Down | move the cursor | scroll by one line | move between the fields and the button |
| Enter | open a group, or run a command | not used | go to the next field; on the button, execute |
| Esc | one level back | remove the focus | close the dialog |
| Left, Right | not used | not used | move inside the text of a field |
| Ctrl+Q | quit | quit | quit |

In the confirmation, Up and Down move between the answers, Enter takes the answer, and Esc does the same as `No`. In a list in the output panel, such as the peers, Up and Down move the cursor and Enter takes the row. The file window has its own keys (3.7).

## 3. Requirements

### 3.1 Navigation

| # | Requirement |
|---|---|
| N1 | All lists are vertical. |
| N2 | The top level holds `connections`, `daemon`, `quickshare`, `status`, `start`, `shutdown`, as `dropf` does. The last three repeat commands of `daemon`, so that they are fewer presses away. |
| N3 | `daemon` holds `status`, `start`, `shutdown`, `cache-reset`, `gc`. |
| N4 | The commands panel shows at most 4 rows. The cursor moves inside them, and the list shifts only when the cursor reaches an edge. The cursor does not wrap around. |
| N5 | When rows are hidden, the panel says how many: `↑ 1 more` in its top border, `↓ 1 more` in its bottom border. |
| N6 | A command is a tree. Enter on a group opens its children; Enter on any other command runs it. A group is marked with `›`. |
| N7 | Inside a group the title names the path, for example `Commands: daemon`. A path that does not fit loses its leading parts. |
| N8 | Going back puts the cursor on the entry that was left. |
| N9 | Esc removes the focus from the output panel, or else goes one level back. On the top menu it does nothing. |
| N10 | Ctrl+Q quits from anywhere. |
| N11 | In a command with several steps, such as a list and then a dialog, Esc goes back one step. |

### 3.2 Output

| # | Requirement |
|---|---|
| O1 | Running a command shows its output in the output panel and moves the focus there. |
| O2 | After Esc the output stays until another command is run. Before the first command the panel says `Choose a command and press Enter`. |
| O3 | The panel that has the focus has a double border. |
| O4 | The footer names only the keys that do something at this moment. |
| O5 | When the output has more lines than the panel, the bottom border shows which are visible: `lines 1-8 of 30`. A wrapped line counts as more than one. |
| O6 | A command that returns data shows it as the JSON that `dropf` prints with `--list`. There are no tables. |
| O7 | A line that is wider than the panel continues on the next line. Nothing is cut, and there is no sideways scrolling. |
| O8 | When there is no data, the panel says `No values present`. |

### 3.3 Input dialog and messages

All commands use one dialog. A command gives only its description and its fields, each with a label, a hint, a flag "required", a flag "hidden" and a value it starts with. A field is a text or a switch between `yes` and `no`; Enter on a switch changes it. The button, the order of the parts and the messages are the same for all commands. The code keeps this generic: there is no dialog per command.

| # | Requirement |
|---|---|
| D1 | A command with fields opens the dialog in the output panel. A command without fields runs at once on Enter, unless it asks for confirmation (3.4). |
| D2 | The dialog shows from top to bottom: the description of the command, the fields, the button `[ Execute operation ]`, and a hint. |
| D3 | The hint explains the field or button under the cursor. |
| D4 | A required field has `*` before its label. |
| D5 | A hidden field shows `•` for each character, so that `*` only means "required". |
| D6 | If a required field is empty, nothing runs, the cursor moves to that field, and the hint says `Required field: <label>`. |
| D7 | The messages are: `Executing operation...`; `Operation completed`, followed by the result of the command, if it has one; `Operation failed:` followed by the reason. |
| D8 | After a failure the typed values stay, so that they can be corrected. |
| D9 | Esc closes the dialog, and the typed values are not kept. |

### 3.4 Confirmation

For now only these ask for confirmation, with one rule for all of them: every entry of `connect`, `rm`, `kill`, `revoke` and `disconnect`, including `all` (3.5 and 3.6), and `shutdown`, both the one in the top menu and the one in `daemon`. Every other command runs without a question. The question for `shutdown` also says that access keys and quickshare links will be lost.

| # | Requirement |
|---|---|
| C1 | A command that asks does not run before its question is answered with `Yes`. The question comes last: after a row is chosen from a list and after `[ Execute operation ]` is pressed. |
| C2 | The question appears in the output panel, which takes the focus: the description of the command, what it acts on, `Execute operation?`, and under it the answers `Yes` and `No`, one below the other. A peer is shown with its address and its whole fingerprint. |
| C3 | The cursor starts on `No`, for every command that asks. |
| C4 | Enter on `Yes` runs the command. |
| C5 | Enter on `No`, or Esc, does not run the command and goes back one step: to the dialog, with the typed values kept, or to the list, or else to the commands panel, where the output panel shows what it showed before. |
| C6 | `share add` asks no question, but shows in its dialog the warning that `dropf` prints for it, about the time it takes to hash a large file. |

### 3.5 Connect

`connections › connect` is a group of five commands.

| Command | In `dropf` | Steps |
|---|---|---|
| `new peer` | `connect <address> --secret` | `* Address` and `* Access key`, confirmation |
| `known peer` | `reconnect <fingerprint>` | list of peers, confirmation |
| `current peer` | `reconnect` | confirmation |
| `known peer, new address` | `connect <address> --fingerprint` | list of peers, `* Address`, confirmation |
| `current peer, new address` | `connect <address>` | `* Address`, confirmation |

| # | Requirement |
|---|---|
| P1 | The list of peers holds the trusted-out peers, those this node has connected to. A row shows the address and the start of the fingerprint. |
| P2 | The current peer is the one whose connection was updated last. It is marked `current`. |
| P3 | `reconnect` is not an entry of the `connections` menu: `current peer` and `known peer` do what it does. |

### 3.6 Choosing what to act on

`rm`, `kill`, `revoke` and `disconnect` are groups, like `connect`.

| Group | Entries |
|---|---|
| `connections access rm`, `connections share rm`, `quickshare rm`, `connections download kill`, `connections revoke` | `from list`, `enter manually`, `all` |
| `connections disconnect` | `from list`, `enter manually`, `current peer`, `all` |

| # | Requirement |
|---|---|
| S1 | `from list` shows what can be chosen. Enter on a row asks for confirmation. |
| S2 | `enter manually` has one required field: `Id`, or `Fingerprint` for `revoke` and `disconnect`. The first characters are enough, because the daemon matches the start. |
| S3 | `all` does what `rm-all`, `kill-all` and `--all` do in `dropf`. It has no fields and asks at once. |
| S4 | `current peer` does what `disconnect --current` does in `dropf`. |
| S5 | `rm-all`, `kill-all` and `--all` are not entries of their own. |
| S6 | One row is chosen at a time: there is no marking. Enter on the row asks for confirmation. |

### 3.7 File window

`share add` and `quickshare add` start with choosing in the file system.

| Key | On a folder | On a file |
|---|---|---|
| Up, Down | move the cursor | move the cursor |
| Right | open the folder | nothing |
| Left | go to the parent folder | go to the parent folder |
| Enter | choose it (`quickshare add` only) | choose it |
| Esc | close the window | close the window |

| # | Requirement |
|---|---|
| F1 | The window takes the whole screen. |
| F2 | It opens in the home folder. The title names the current folder; a path that does not fit loses its leading parts. |
| F3 | Folders come first and end with `/`. A file is shown with its size. |
| F4 | Files and folders whose name starts with a dot are not shown. |
| F5 | `quickshare add` takes a file or a folder. `share add` takes a file only, as the daemon does, so Enter on a folder does nothing there. |
| F6 | After the choice the dialog of the command opens, with the chosen path at its top. |
| F7 | Left goes up from the home folder too, as far as the root. On Windows, Left at the root of a drive shows the list of drives. |
| F8 | A folder without access shows `Access denied`, and the window stays where it was. |
| F9 | A link to a folder behaves as a folder, so that `~/storage` of Termux works like any other. |

### 3.8 Adding a file

The dialogs of these two commands take the whole screen, like the file window.

| # | Requirement |
|---|---|
| A1 | `quickshare add` has the switches `Secure` and `Single use`, both `yes` at the start, and the hidden field `Password`. The cursor starts on `Secure`. |
| A2 | `Password` is shown only while `Secure` is `yes`. Left empty, the daemon makes one up. |
| A3 | The result of `quickshare add` shows the link and the password. |
| A4 | `share add` has the optional field `Alias` and the field `Timeout, minutes`, filled with `10`. The cursor starts on the button. |
| A5 | The timeout is sent to the daemon in milliseconds. |

### 3.9 QR code

| # | Requirement |
|---|---|
| Q1 | On the result of `quickshare add`, Enter shows the QR code of the link. `quickshare show` opens the same screen for the chosen link. |
| Q2 | The screen takes the whole terminal: the link, then the code. The code is black on white whatever the theme. |
| Q3 | The links are chosen as `dropf` does: the external one if there is one, else the wireless ones, else the Ethernet ones. With several links, Left and Right switch between them. |
| Q4 | For an Ethernet link the screen warns that wireless devices may not be able to connect. |
| Q5 | If the code does not fit, the screen says so and shows the link. |
| Q6 | For an expired link the screen says that no code can be made. |

### 3.10 The whole command tree

The order is the order in the menu: what is used more comes first, what removes comes last.

| Group | Entries |
|---|---|
| top | `connections ›`, `daemon ›`, `quickshare ›`, `status`, `start`, `shutdown` |
| `connections` | `connect ›`, `browse ›`, `download ›`, `share ›`, `current`, `trusted-out`, `trusted-in`, `access ›`, `discovery ›`, `ping ›`, `traffic`, `disconnect ›`, `revoke ›` |
| `connections browse` | `ls`, `get ›` |
| `connections download` | `ls`, `kill ›` |
| `connections share` | `add`, `ls`, `rm ›` |
| `connections access` | `generate`, `ls`, `show ›`, `rm ›` |
| `connections discovery` | `ls` |
| `daemon` | `status`, `start`, `shutdown`, `cache-reset`, `gc` |
| `quickshare` | `add`, `ls`, `show ›`, `rm ›` |

| # | Requirement |
|---|---|
| T1 | `get ›`, both `show ›` and `ping ›` are groups with `from list` and `enter manually`, as in 3.6. They ask no confirmation. |
| T2 | `ping ›` also has `current peer`, its first entry. |
| T3 | `access generate` runs at once and shows the new key as `access show` does, with the note that it works once, for 10 minutes, and must be sent over a secure channel. |
| T4 | `browse get` opens a dialog after the file is chosen, with the optional field `File name`, filled with the name of the file. |
| T5 | `download ls` runs at once and shows everything. It has no filter by status and no limit. |

### 3.11 What a row of a list shows

A row is one line. A name that does not fit is cut in the middle, and its extension stays. An empty list says `No values present`.

| List | Row | First |
|---|---|---|
| access keys | start of the id, time of expiry. The key itself is not shown. | newest |
| shared files | name, size | newest |
| files of the peer | name, size | newest |
| quickshare links | file name, size, `expired` when it is | newest |
| downloads | file name, status | newest |
| peers this node connected to | address, start of the fingerprint, `current` | the current one |
| peers that connected to this node (`revoke`) | start of the fingerprint, date of the last change | newest |

### 3.12 The daemon and running commands

| # | Requirement |
|---|---|
| G1 | If the daemon does not answer when `dropft` starts, the output panel says `The daemon is not running. Choose start.` and the cursor is on `start`. |
| G2 | A command that fails because the daemon is not running shows the same message. |
| G3 | After the daemon is restarted, commands work without restarting `dropft`. |
| G4 | The screen stays responsive while a command runs. A second command does not start before the first one ends: the panel says `Another operation is still running`. |
| G5 | The result of a command appears in the output panel when it arrives, also after Esc. |
| G6 | Ctrl+Q quits at once, also while a command runs. |

### 3.13 A small terminal

| # | Requirement |
|---|---|
| Z1 | With fewer than 18 lines the output panel gets smaller first. The commands panel keeps its 4 rows. This matters on a phone, where the keyboard takes part of the screen. |
| Z2 | Below 40 columns by 12 lines only `Make the terminal at least 40 x 12` is shown. |
| Z3 | On a larger terminal the panels take the whole width and height. |

### 3.14 Text on the screen

| # | Requirement |
|---|---|
| V1 | Names and other text from a peer or from the daemon are shown without escape sequences and control characters. |
| V2 | Access keys and passwords that are typed are not written to any log. |
| V3 | Nothing is printed over the screen: no banner and no log of a library. |

## 4. Scenarios

### 4.1 Start

```
╔═ Commands ═══════════════════════════╗
║ > connections ›                      ║
║   daemon ›                           ║
║   quickshare ›                       ║
║   status                             ║
╚════════════════════════════ ↓ 2 more ╝
┌─ Output ─────────────────────────────┐
│ Choose a command and press Enter     │
│                                      │
│                                      │
│                                      │
│                                      │
│                                      │
│                                      │
│                                      │
└──────────────────────────────────────┘
 ↑↓ move  Enter open  ^Q quit
```

### 4.2 Down five times: the list has shifted

```
╔═ Commands ═════════════════ ↑ 2 more ╗
║   quickshare ›                       ║
║   status                             ║
║   start                              ║
║ > shutdown                           ║
╚══════════════════════════════════════╝
 ↑↓ move  Enter run  ^Q quit
```

### 4.3 Enter on `daemon`: a group

```
╔═ Commands: daemon ═══════════════════╗
║ > status                             ║
║   start                              ║
║   shutdown                           ║
║   cache-reset                        ║
╚════════════════════════════ ↓ 1 more ╝
 ↑↓ move  Enter run  Esc back  ^Q quit
```

### 4.4 Enter on `connections`: a group

```
╔═ Commands: connections ══════════════╗
║ > connect ›                          ║
║   browse ›                           ║
║   download ›                         ║
║   share ›                            ║
╚════════════════════════════ ↓ 9 more ╝
 ↑↓ move  Enter open  Esc back  ^Q quit
```

### 4.5 Enter on `status`: the focus moves down

```
┌─ Commands ───────────────────────────┐
│   connections ›                      │
│   daemon ›                           │
│   quickshare ›                       │
│ > status                             │
└──────────────────────────── ↓ 2 more ┘
╔═ Output: status ═════════════════════╗
║ Operation completed                  ║
║ {                                    ║
║   "systemInfo" : {                   ║
║     "java.version" : "25.0.5",       ║
║     "os.name" : "Linux",             ║
║     "os.arch" : "aarch64",           ║
║     "Runtime.getRuntime().maxMemory()║
║ " : "268435456 bytes (256MB)",       ║
╚═════════════════════ lines 1-8 of 30 ╝
 ↑↓ scroll  Esc back  ^Q quit
```

### 4.6 Down twice: the output scrolls

```
╔═ Output: status ═════════════════════╗
║   "systemInfo" : {                   ║
║     "java.version" : "25.0.5",       ║
║     "os.name" : "Linux",             ║
║     "os.arch" : "aarch64",           ║
║     "Runtime.getRuntime().maxMemory()║
║ " : "268435456 bytes (256MB)",       ║
║     "java.vendor" : "Termux"         ║
║   },                                 ║
╚════════════════════ lines 3-10 of 30 ╝
 ↑↓ scroll  Esc back  ^Q quit
```

### 4.7 Esc: the focus is in the menu again, the output stays

```
╔═ Commands ═══════════════════════════╗
║   connections ›                      ║
║   daemon ›                           ║
║   quickshare ›                       ║
║ > status                             ║
╚════════════════════════════ ↓ 2 more ╝
┌─ Output: status ─────────────────────┐
│   "systemInfo" : {                   │
│     "java.version" : "25.0.5",       │
│     "os.name" : "Linux",             │
│     "os.arch" : "aarch64",           │
│     "Runtime.getRuntime().maxMemory()│
│ " : "268435456 bytes (256MB)",       │
│     "java.vendor" : "Termux"         │
│   },                                 │
└──────────────────── lines 3-10 of 30 ┘
 ↑↓ move  Enter run  ^Q quit
```

### 4.8 Enter on `connect`: five commands

```
╔═ Commands: connections › connect ════╗
║ > new peer                           ║
║   known peer                         ║
║   current peer                       ║
║   known peer, new address            ║
╚════════════════════════════ ↓ 1 more ╝
 ↑↓ move  Enter open  Esc back  ^Q quit
```

### 4.9 Enter on `new peer`: the input dialog

```
┌─ Commands: connections › connect ────┐
│ > new peer                           │
│   known peer                         │
│   current peer                       │
│   known peer, new address            │
└──────────────────────────── ↓ 1 more ┘
╔═ connections › connect › new peer ═══╗
║ Connect to a peer with its address   ║
║ and a one-time access key.           ║
║                                      ║
║ * Address                            ║
║ > _                                  ║
║ * Access key                         ║
║                                      ║
║   [ Execute operation ]              ║
║ Hint: host and port of the peer      ║
╚══════════════════════════════════════╝
 ↑↓ field  Enter next  Esc back  ^Q quit
```

### 4.10 All fields are filled, the cursor is on the button

```
╔═ connections › connect › new peer ═══╗
║ Connect to a peer with its address   ║
║ and a one-time access key.           ║
║                                      ║
║ * Address                            ║
║   192.0.2.30:18181                   ║
║ * Access key                         ║
║   ••••••••••••••                     ║
║ > [ Execute operation ]              ║
║ Hint: press Enter to execute         ║
╚══════════════════════════════════════╝
 ↑↓ field  Enter run  Esc back  ^Q quit
```

### 4.11 Enter on the button: the confirmation

```
╔═ connections › connect › new peer ═══╗
║ Connect to a peer with its address   ║
║ and a one-time access key.           ║
║ 192.0.2.30:18181                     ║
║                                      ║
║ Execute operation?                   ║
║   Yes                                ║
║ > No                                 ║
╚══════════════════════════════════════╝
 ↑↓ choose  Enter ok  Esc back  ^Q quit
```

### 4.12 Enter on `Yes`: success

```
╔═ connections › connect › new peer ═══╗
║ Operation completed                  ║
╚══════════════════════════════════════╝
 Esc back  ^Q quit
```

### 4.13 Failure: the values stay

```
╔═ connections › connect › new peer ═══╗
║ Connect to a peer with its address   ║
║ and a one-time access key.           ║
║ * Address                            ║
║   192.0.2.30:18181                   ║
║ * Access key                         ║
║   ••••••••••••••                     ║
║ > [ Execute operation ]              ║
║ Operation failed: target address is  ║
║ unreachable                          ║
╚══════════════════════════════════════╝
 ↑↓ field  Enter run  Esc back  ^Q quit
```

### 4.14 `known peer`: the list of peers

```
╔═ connections › connect › known peer ═╗
║ > 192.0.2.30:18181  fake-fp1  current║
║   192.0.2.41:18181  fake-fp2         ║
╚══════════════════════════════════════╝
 ↑↓ move  Enter run  Esc back  ^Q quit
```

### 4.15 Enter on a peer: the confirmation

```
╔═ connections › connect › known peer ═╗
║ Connect to a known peer              ║
║ 192.0.2.41:18181                     ║
║ fake-fingerprint-of-the-second-peer- ║
║ 0123456789012345678901234567         ║
║                                      ║
║ Execute operation?                   ║
║   Yes                                ║
║ > No                                 ║
╚══════════════════════════════════════╝
 ↑↓ choose  Enter ok  Esc back  ^Q quit
```

### 4.16 `known peer, new address`: the field after a peer is chosen

```
╔═ connect › known peer, new address ══╗
║ Connect to a known peer at a new     ║
║ address.                             ║
║ Peer: 192.0.2.41:18181  fake-fp2     ║
║                                      ║
║ * Address                            ║
║ > _                                  ║
║                                      ║
║   [ Execute operation ]              ║
║ Hint: host and port of the peer      ║
╚══════════════════════════════════════╝
 ↑↓ field  Enter next  Esc back  ^Q quit
```

### 4.17 `download ls`: data as JSON

```
╔═ Output: download ls ════════════════╗
║ Operation completed                  ║
║ [ {                                  ║
║   "operation" : "fake-operation-1",  ║
║   "fingerprint" : "fake-fingerprint- ║
║ of-a-peer",                          ║
║   "file" : "/home/u/photos.zip",     ║
║   "progress" : "0%",                 ║
║   "status" : "DOWNLOADING",          ║
╚═════════════════════ lines 1-8 of 24 ╝
 ↑↓ scroll  Esc back  ^Q quit
```

### 4.18 Enter on `all`: the confirmation

```
┌─ Commands: connections › share › rm ─┐
│   from list                          │
│   enter manually                     │
│ > all                                │
└──────────────────────────────────────┘
╔═ connections › share › rm › all ═════╗
║ Remove all shared files              ║
║                                      ║
║ Execute operation?                   ║
║   Yes                                ║
║ > No                                 ║
╚══════════════════════════════════════╝
 ↑↓ choose  Enter ok  Esc back  ^Q quit
```

### 4.19 Enter on `Yes`: done

```
╔═ connections › share › rm › all ═════╗
║ Operation completed                  ║
╚══════════════════════════════════════╝
 Esc back  ^Q quit
```

### 4.20 Enter on `disconnect`: a group

```
╔═ Commands: connections › disconnect ═╗
║ > from list                          ║
║   enter manually                     ║
║   current peer                       ║
║   all                                ║
╚══════════════════════════════════════╝
 ↑↓ move  Enter open  Esc back  ^Q quit
```

### 4.21 `enter manually`: the field

```
╔═ disconnect › enter manually ════════╗
║ Disconnect trusted-out connection    ║
║                                      ║
║ * Fingerprint                        ║
║ > _                                  ║
║                                      ║
║   [ Execute operation ]              ║
║ Hint: the first characters are enough║
╚══════════════════════════════════════╝
 ↑↓ field  Enter next  Esc back  ^Q quit
```

### 4.22 `from list`: one row is chosen

```
╔═ share › rm › from list ═════════════╗
║ > photos.zip                         ║
║   notes.txt                          ║
║   report.pdf                         ║
║   setup.exe                          ║
╚════════════════════════════ ↓ 3 more ╝
 ↑↓ move  Enter ok  Esc back  ^Q quit
```

### 4.23 Enter on a row: the confirmation

```
╔═ share › rm › from list ═════════════╗
║ Remove shared file                   ║
║ photos.zip                           ║
║                                      ║
║ Execute operation?                   ║
║   Yes                                ║
║ > No                                 ║    
╚══════════════════════════════════════╝
 ↑↓ choose  Enter ok  Esc back  ^Q quit
```

### 4.24 `quickshare add` or `share add`: the file window

```
╔═ ~/storage/downloads ════════════════╗
║ > camera/                            ║
║   documents/                         ║
║   music/                             ║
║   archive.zip                  14.2MB║
║   notes.txt                     4.9KB║
║   video.mp4                     1.4GB║
║                                      ║
║                                      ║
╚══════════════════════════════════════╝
 → open  ← up  Enter select  Esc cancel
```

### 4.25 Right on `camera/`: inside the folder

```
╔═ ~/storage/downloads/camera ═════════╗
║ > 2026/                              ║
║   photo-001.jpg                 2.1MB║
║   photo-002.jpg                 1.8MB║
╚══════════════════════════════════════╝
 → open  ← up  Enter select  Esc cancel
```

### 4.26 `quickshare add`: the dialog

```
╔═ quickshare › add ═══════════════════╗
║ File: ~/storage/downloads/video.mp4  ║
║                                      ║
║ > Secure        [ yes ]              ║
║   Password                           ║
║                                      ║
║   Single use    [ yes ]              ║
║                                      ║
║   [ Execute operation ]              ║
║ Hint: Enter switches yes and no      ║
╚══════════════════════════════════════╝
 ↑↓ field  Enter ok  Esc back  ^Q quit
```

### 4.27 `quickshare add`: the result

```
╔═ quickshare › add ═══════════════════╗
║ Operation completed                  ║
║ Link:                                ║
║ http://192.0.2.10:18181/s/qs/fake-id ║
║ Password: fake-password              ║
╚══════════════════════════════════════╝
 Enter QR code  Esc back  ^Q quit
```

### 4.28 `share add`: the dialog

```
╔═ connections › share › add ══════════╗
║ File: ~/storage/downloads/video.mp4  ║
║ Hashing a large file takes long.     ║
║ Do not turn off the screen.          ║
║                                      ║
║   Alias                              ║
║                                      ║
║   Timeout, minutes                   ║
║   10                                 ║
║ > [ Execute operation ]              ║
║ Hint: press Enter to execute         ║
╚══════════════════════════════════════╝
 ↑↓ field  Enter run  Esc back  ^Q quit
```

### 4.29 Enter on the result: the QR code

```
 http://192.0.2.10:18181/s/qs/fake-id

     ██████████████████████████████
     ██                          ██
     ██    (the QR code itself,   ██
     ██         16 rows)         ██
     ██████████████████████████████

 ←→ other link  Esc back  ^Q quit
```

### 4.30 Enter on `shutdown`: the confirmation

```
╔═ daemon › shutdown ══════════════════╗
║ Daemon shutdown                      ║
║ Access keys and quickshare links     ║
║ will be lost.                        ║
║                                      ║
║ Execute operation?                   ║
║   Yes                                ║
║ > No                                 ║
╚══════════════════════════════════════╝
 ↑↓ choose  Enter ok  Esc back  ^Q quit
```

## 5. Not in this iteration

- Output that updates by itself, which `dropf` does with `--live`.
- Choosing several rows at once.
- Switching between a table and a list.
- The filter of `download ls` by status, and its limit.
- Details of a failure, which `dropf` shows with `--stacktrace`.
- Moving through the menu without Enter, which is not in the default extra keys row of Termux. The keyboard has to be open.

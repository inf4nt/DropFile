# Spec: TUI components

Status: in progress (2026-12-31, revised 2027-01-01). Implemented through stage: 11 of 12.

The parts that all screens of `dropft` are built from: the frame, the keys, the table, the file picker, dialogs, forms and details. Signatures are in [architecture.md](architecture.md), section 5.3; what the Toolkit of TamboUI gives and what it does not is in its sections 2.3 and 9. What each section does with these parts is in [commands.md](commands.md).

About the mock-ups. They were drawn by the throw-away prototype, not by hand, and are exact to the character, except that long runs of empty lines are shortened. Text cannot show styles: the row or button with the cursor is drawn reversed, headers and titles bold, the last line dim, the path field underlined, and a text field that has the focus shows its cursor. The column of `█` and `│` at the right edge of a list is its scroll bar. Names, ids, keys and passwords in them are invented.

## 1. Frame

```
line 1          dropft: <title of the full screen>                    paused, press a key
line 2          content: a table, details, a form ...
...
last but one    a message, or what is going on
last            the keys that work now; ^N means Ctrl+N
```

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
Daemon: running
Enter open  Esc quit  ^G actions
```

| # | Stage | Requirement | Check |
|---|---|---|---|
| K1 | 1 | The first line shows `dropft: ` and the title of the topmost full screen, bold. An open dialog does not change it. | `TuiApplicationTest` |
| K2 | 1 | The last line but one shows the text given to `MessageLine` for 10 seconds; without one, `status()` of the topmost full screen; without that, nothing. A long text is cut in the middle, so that the end of a message, such as "answers" or "connected", stays. | `TuiApplicationTest`, `MessageLineTest` |
| K3 | 1 | The last line shows the keys of the top screen (of the dialog, if one is open) as `<key> <name>` in the order of `actions()`, with two spaces between them. Left out are actions that are not available, actions without a key, and a hint that does not fit as a whole; the next ones are then tried. After them always stands `Esc <name>`, and on a full screen `^G actions`. The name for Esc is that of the action with this key; without such an action it is `quit` on the first screen and `back` on every other one. | `TuiApplicationTest` at widths 40 and 80 |
| K4 | 1 | Letters, digits and punctuation are never shortcuts: a text field takes them as text, and everywhere else they do nothing. While a text field has the focus, the actions with Ctrl work as on the screen around it, and Enter, Esc, Space, Backspace, Delete, Home, End, Left and Right belong to the field, so Delete in a field never removes a row. | `TuiApplicationTest`, `DataTableTest`, `FilePickerTest` |
| K5 | 1 | Below 40 columns or 12 lines only "Need 40x12, now 39x5" is drawn, and only the quit keys work. After the terminal has grown, the screen is as it was. | `TuiApplicationTest` |
| K6 | 1 | Ctrl+G on a full screen opens the dialog "Actions: <title>" with one line per action in the order of `actions()`: the key, then the name. An action without a key has nothing in the first column; one that is not available ends with "(not available now)". Enter closes the dialog and runs the action of the line. Enter on a full screen that has no action of its own for it opens the same dialog. In a dialog Ctrl+G does nothing. | `TuiApplicationTest` |
| K7 | 1 | Esc goes one step back. The order: close the dialog; leave a text field; stop reading a folder; clear an applied filter; close the full screen; on the first screen quit. | `TuiApplicationTest`, `FilePickerTest` |
| K8 | 1 | Ctrl+Q and Ctrl+C quit, from every screen, dialog and text field, and also when the window is too small. | `TuiApplicationTest` |
| K9 | 5 | While files are still being added, both quit keys, and Esc on the first screen, first open the question "quit": "Files are still being added. Those that wait will not be added. Quit?" with their names, default No. Ctrl+Q or Ctrl+C in this question quits at once, also if the window is too small to show it. | `TuiApplicationTest` |
| K10 | 1 | A key whose action is not available shows the message "Not available now: <name>". A key without a meaning on the screen does nothing. | `TuiApplicationTest` |
| K11 | 1 | Shift and Caps Lock make no difference for a combination with Ctrl. Together with Alt it is not a shortcut. | `ShortcutTest` |
| K12 | 1 | Mouse capture stays off, so the selection of the terminal works and full values can be copied with it. No function key is used. | by hand; review |

```
dropft: connections share
  Alias                          Size      State   Id           Created
* Annual report for…(signed).pdf 2.41MB    ok      fake00000001 2026-12-31 19:20
* holiday photos 2026.zip        1.12GB    ok      fake00000002 2026-12-31 18:20
  二〇二六年度の年…料の一覧.docx 715.20KB  ok      fake00000003 2026-12-31 17:20
* notes.tx┌ Actions: connections share ──────────────────────────────┐2-31 16:20
  backup-s│ Enter runs a line. Esc: back, Ctrl+Q: quit               │2-31 15:20
  invoice-│ Enter      details                                       │2-31 14:20
* invoice-│ Ctrl+N     add                                           │2-31 13:20
  メモ.txt│ Ctrl+D     rm                                            │2-31 12:20
  setup.ex│ Ctrl+X     rm-all                                        │2-31 11:20
          │ Space      mark                                          │
          │ Ctrl+T     mark all                                      │
          │ Ctrl+F     filter                                        │
          │ Ctrl+O     sort                                          │
          │ Ctrl+R     refresh                                       │
          └──────────────────────────────────────────────────────────┘


                                                                   4 marked  1/9

Enter choose  Esc cancel
```

```
Need 40x12, now 39x5
```

## 2. Text

| # | Stage | Requirement | Check |
|---|---|---|---|
| K13 | 1 | Text that is not a constant of the program is cleaned before it is drawn (A22 in `architecture.md`). | `DisplayTextTest` |
| K14 | 1 | Widths are counted in terminal columns: a Chinese or Japanese character takes two, a combining character none. A cut never leaves half a character. | `DisplayTextTest` |
| K15 | 1 | A text that is cut shows `…` at the cut: at the end for ordinary cells and messages, at the start for the path line of the picker, in the middle for file names and addresses. The cut in the middle keeps an extension of up to 10 characters, its dot included. Of the columns that the extension and the `…` leave, one third, rounded down, goes to the end of the name and the rest to its start: `Annual report for…(signed).pdf`. If less than 2 columns are left, the text is cut at the end instead. | `DisplayTextTest` |
| K16 | 1 | Times are shown in the time zone of the machine: `2026-12-31 18:20` in tables, `2026-12-31 18:20:07 +02:00` in details. (The CLI prints UTC without saying so, `cli/util/DateUtils.java:8-10`; `cli/` is `dropfile-cli/src/main/java/com/evolution/dropfilecli/`.) Time left is `9:41`, and `expired` when it is over. | `TimesTest` |

## 3. Keys

Every key means the same on every screen. Navigation uses Enter, Esc, Tab, Space, Backspace and the movement keys; everything else is a combination with Ctrl, and Delete is a second key for removing. `Shortcut` is the only class that compares keys. Not in it are the movement keys (arrows, PgUp, PgDn, Home, End): the element that has the focus uses them. All values are created in stage 1, so that the map is in one place from the start.

| Value | Key | Meaning everywhere |
|---|---|---|
| `OPEN` | Enter | open, show, or run what is under the cursor; press the focused button; submit a form |
| `BACK` | Esc | one step back (K7) |
| `PARENT` | Backspace | the folder above; in a text field: delete the character before the cursor |
| `SELECT` | Space | select: mark a row, choose a file or folder, change a yes/no field |
| `NEXT` | Tab | the next field, button or link; in the picker: the path field, and there: complete the name |
| `PREVIOUS` | Shift+Tab | the previous field, button or link |
| `ARROWS` | the four arrows | only a hint, for a choice in a form, which uses them itself |
| `NEW` | Ctrl+N | make something new: `add`, `generate`, `connect`, `get` |
| `REMOVE` | Ctrl+D or Delete | remove the chosen rows: `rm`, `kill`, `revoke`, `disconnect` |
| `REMOVE_ALL` | Ctrl+X | remove everything: `rm-all`, `kill-all`, `revoke all`, `disconnect all` |
| `RECONNECT` | Ctrl+E | `reconnect` |
| `PING` | Ctrl+Y | `ping` |
| `SELECT_VISIBLE` | Ctrl+T | mark all visible rows, or unmark them if all are marked |
| `FILTER` | Ctrl+F | type a filter |
| `SORT` | Ctrl+O | choose the column to sort by |
| `STATUS` | Ctrl+L | show only downloads with one status |
| `HIDDEN_FILES` | Ctrl+U | show or hide hidden files |
| `REFRESH` | Ctrl+R | load again now |
| `HELP` | Ctrl+G | the list of all actions of this screen |
| `QUIT` | Ctrl+Q or Ctrl+C | quit |
| `NONE` | no key | `shutdown`, `cache-reset`, `gc`: rare, and the first one is easy to regret. They are in the list of actions only |

`label()` is the long form for texts and the list of actions (`Ctrl+N`), `hint()` the short one for the last line (`^N`). `matches` compares key codes and characters. It does not use `KeyEvent.isSelect()`, `isConfirm()` or `isQuit()` of TamboUI, whose bindings join Enter with Space.

**Combinations that are not used.** Only the last one may be given a meaning later.

| Keys | Reason |
|---|---|
| Ctrl+H, I, J, M | They arrive as Backspace, Tab, Enter and Enter: the terminal sends the same byte. |
| Ctrl+Shift+letter | It arrives like Ctrl+letter. |
| Ctrl+A, Ctrl+B | The command keys of GNU screen and tmux, which keep them. |
| Ctrl+P | `docker exec -it` waits after it, because Ctrl+P Ctrl+Q detaches from the container. |
| Ctrl+S | Stops the output where the flow control of the terminal is on. The screen then looks frozen. |
| Ctrl+V | Pastes in Windows Terminal and others. |
| Ctrl+W | Closes the tab of a terminal in a browser, and deletes a word in the text fields of the Toolkit. |
| Ctrl+Z | People expect that it suspends the program, which `dropft` does not do. |
| Ctrl+K | No action needs it. In the terminal of VS Code it starts a longer shortcut. |

**What arrives** (tried on 2027-01-01 unless it says otherwise)

| Environment | Result |
|---|---|
| a Linux terminal in the mode that the Panama backend sets | all 26 letters |
| tmux 3.6 | all except Ctrl+B |
| GNU screen 4.09 | all except Ctrl+A; with `defflow on` in its settings also without Ctrl+Q and Ctrl+S |
| the Windows pseudo console, both backends | all |
| Windows Terminal (from its default settings) | no combination of Ctrl and a letter is taken, except that Ctrl+C copies while text is selected and Ctrl+V pastes |
| SSH (from the manual of OpenSSH) | nothing is taken except `~` after a line break |
| VS Code, JetBrains, terminals in a browser (from their documentation) | VS Code keeps Ctrl+F, JetBrains many combinations until "Override IDE shortcuts" is on, a browser Ctrl+N, Ctrl+T and Ctrl+W |

Ctrl+Q and Ctrl+S are the flow control of old terminals. Both backends switch it off, so Ctrl+Q arrives. Where it does not, Ctrl+C does the same, and so does Esc on the first screen. Every other action can also be run from the list that Ctrl+G opens.

## 4. Table

`DataTable` with `Column` and `TableActions`. Every list of rows is this table: the sections, the picker and the result dialog. It is built on `Toolkit.table`, which draws the header and the rows; everything in the requirements below is ours. The menu is a plain `Toolkit.list`, because its entries need no columns, order and filter.

```
dropft: connections share
  Alias                          Size      State   Id           Created
  Annual report for…(signed).pdf 2.41MB    ok      fake00000001 2026-12-31 19:20
  holiday photos 2026.zip        1.12GB    ok      fake00000002 2026-12-31 18:20
  二〇二六年度の年…料の一覧.docx 715.20KB  ok      fake00000003 2026-12-31 17:20
  notes.txt                      4.88KB    broken  fake00000004 2026-12-31 16:20
  backup-server-01.tar.gz        3.50GB    ok      fake00000005 2026-12-31 15:20
  invoice-1024.pdf               88.10KB   ok      fake00000006 2026-12-31 14:20
  invoice-1025.pdf               91.44KB   ok      fake00000007 2026-12-31 13:20
  メモ.txt                       1.02KB    ok      fake00000008 2026-12-31 12:20
  setup.exe                      55.50MB   ok      fake00000009 2026-12-31 11:20


                                                                             1/9

Enter details  ^N add  ^D rm  ^X rm-all  Space mark  Esc back  ^G actions
```

```
dropft: connections share
  Alias                Size      State
  Annual r…gned).pdf   2.41MB    ok
  holiday p…2026.zip   1.12GB    ok
  二〇二六…一覧.docx   715.20KB  ok
  notes.txt            4.88KB    broken
  backup-se…01.tar.gz  3.50GB    ok
  invoice-1024.pdf     88.10KB   ok
  invoice-1025.pdf     91.44KB   ok
                                     1/9

Enter details  Esc back  ^G actions
```

While the filter is typed. The marked rows are hidden:

```
dropft: connections share
  Alias                          Size      State   Id           Created
  invoice-1024.pdf               88.10KB   ok      fake00000006 2026-12-31 14:20
  invoice-1025.pdf               91.44KB   ok      fake00000007 2026-12-31 13:20


Filter: invoice                                               3 marked  2/2 of 9

Enter keep filter  ^N add  ^D rm  ^X rm-all  Esc clear filter  ^G actions
```

```
dropft: connections share
  Alias                Size      State
  invoice-1024.pdf     88.10KB   ok
  invoice-1025.pdf     91.44KB   ok


Filter: invoice       3 marked  2/2 of 9

Enter keep filter  Esc clear filter
```

After Enter, with a fourth mark:

```
dropft: connections share
  Alias                          Size      State   Id           Created
  invoice-1024.pdf               88.10KB   ok      fake00000006 2026-12-31 14:20
* invoice-1025.pdf               91.44KB   ok      fake00000007 2026-12-31 13:20


Filter: invoice                                               4 marked  2/2 of 9

Enter details  ^N add  ^D rm  ^X rm-all  ^F filter  Esc clear filter  ^G actions
```

```
dropft: connections download
Nothing matches the filter


Filter: NOTES q?                0/0 of 2

Enter keep filter  Esc clear filter
```

Choosing the order:

```
dropft: connections share
  Alias                Size      State
┌ Sort by ─────────────────────────────┐
│ Alias                                │
│ Size                                 │
│ State                                │
│ Id                                   │
│ Created                              │
└──────────────────────────────────────┘
                           4 marked  1/9

Enter choose  Esc cancel
```

```
dropft: quickshare
  Name                       v Time left
  notes.txt                    used
  photos/                      9:41


                                     1/2

Enter show  ^N add  Esc back  ^G actions
```

| # | Stage | Requirement | Check |
|---|---|---|---|
| T1 | 1 | The area has a header line, rows, and a status line at the bottom. The header stays in place while the rows scroll. A table with marks has a first column of one character: `*` for a marked row, otherwise a space. | `DataTableTest` |
| T2 | 1 | The status line shows on the right the position and the number of visible rows (`12/340`, `0/0` without rows), followed by ` of 500` when a filter hides rows, and before it `4 marked` if rows are marked. On the left it shows `Filter: ` and the text of the filter, if there is one or it is being typed. | `DataTableTest` |
| T3 | 1 | Only the rows that fit on the screen are given to `Toolkit.table`. 100 frames of a table with 10,000 rows take less than 2 seconds in a test. | `DataTableTest` |
| T4 | 1 | The cursor belongs to a row id. After new data, a new order or a changed filter it is on the same row. If that row is gone, it stays at the same position, so it is on the row that followed, or on the last one. | `DataTableTest` |
| T5 | 1 | Marks belong to row ids. New data, a new order and a filter keep them. The mark of a row that is no longer in the data is dropped. | `DataTableTest` |
| T6 | 1 | Up, Down, PgUp, PgDn, Home and End move the cursor. A page is the number of rows that are visible. The cursor stops at both ends. | `DataTableTest` |
| T7 | 1 | Space marks or unmarks the row under the cursor and moves the cursor one row down. Ctrl+T marks all rows that the filter shows, or unmarks them if all of them are marked. Marks of hidden rows do not change. | `DataTableTest` |
| T8 | 1 | Ctrl+F puts the cursor into the filter field of the status line. A row is shown if one of its filter texts contains the typed text; case does not matter, and both sides are compared in Unicode form NFC. The rows change with every typed character. Up, Down, PgUp and PgDn still move the cursor of the table; Home, End, Left and Right move inside the text. | `DataTableTest` with Japanese and with a decomposed `é` |
| T9 | 1 | In the filter field Enter goes back to the rows and keeps the filter, Esc goes back and shows all rows. The last line then starts with `Enter keep filter`, goes on with the actions that have Ctrl, and ends with `Esc clear filter  ^G actions`. While a filter is applied, Esc on the rows clears it first, and the last line says `Esc clear filter`. | `DataTableTest` |
| T10 | 1 | Ctrl+O opens "Sort by" with all columns, also those that are hidden for lack of room; the cursor is on the column that is sorted by now. Choosing a column sorts by it, ascending; choosing it again reverses the order, so Ctrl+O, Enter reverses. The header of that column starts with `^ ` or `v `; if the sign and the title do not fit, they are cut like any other text. | `DataTableTest` |
| T11 | 1 | The order is: the group order (folders before files, failures before successes), which is never reversed; then the chosen or the default order; then the id. Names are compared with `String.CASE_INSENSITIVE_ORDER`. | `DataTableTest` |
| T12 | 1 | An operation on rows takes the marked rows, also those that a filter hides, in the order of the table. If none is marked, it takes the row under the cursor. | `DataTableTest` |
| T13 | 1 | If the minimum widths do not fit, columns are hidden, the one with the largest priority number first. A column with priority 0 is never hidden. The width that is left over goes to the columns in the order of their priority, up to their maximum width; what remains goes to the first column with priority 0. | `DataTableTest` at widths 40, 80 and 120 |
| T14 | 1 | Without rows to show there is no header, and in its place stands one of these texts: `Loading...` before the first data; the hint of the section if there are no rows; `Nothing matches the filter`; `Error: <reason>` if the first load failed. Rows that were loaded once stay when a later load fails. | `DataTableTest`, `LiveScreenTest` (stage 4) |
| T15 | 1 | `showRows`, a filter change and a change of the order take less than 1 second each with 10,000 rows in a test. | `DataTableTest` |
| T16 | 5 | Enter on a row of a section opens its details with full values (section 8). Their title is the name of the section and `: details`. | tests of the sections |

Design notes:

- `showRows` stores for each row its id and the prepared filter text. The filter then only compares strings.
- `Comparator.comparing` over `Collator` was measured: 40 to 400 ms for 10,000 names, against at most 31 ms. That is why T11 names the comparator.
- Measured on Windows 11 with 10,000 rows: sorting 31 ms, filtering 8 ms, one key with its frame 0.8 ms.
- Rows are few in the sections and many only in the picker, so there is no index and no second thread for sorting.

## 5. File picker

`FilePicker` with `LocalFiles` and `FileEntry`. Used by `share add` (files only) and `quickshare add` (files and folders). It is a path line above a `DataTable`.

```
dropft: share add: choose a file
/home/user/docs
Name                                                  Size      Modified
photos/                                                         2026-12-30 20:20
書類/                                                           2026-12-30 20:20
Annual report for the board, fin…rsion 3 (signed).pdf 2.41MB    2026-12-30 20:20
backup-server-01.tar.gz                               3.50GB    2026-12-30 20:20
notes.txt                                             4.88KB    2026-12-30 20:20
old-disk (broken link)


                                                                             1/6

Enter open  Space choose  Backspace up  Tab path  Esc cancel  ^G actions
```

```
dropft: share add: choose a file
/home/user/docs
Name                           Size
photos/
書類/
Annual report f…(signed).pdf   2.41MB
backup-server-01.tar.gz        3.50GB
notes.txt                      4.88KB
old-disk (broken link)
                                     1/6

Enter open  Space choose  Esc cancel
```

With the path field open and "no" typed behind the folder:

```
dropft: share add: choose a file
/home/user/docs/no
Name                           Size
photos/
書類/
Annual report f…(signed).pdf   2.41MB
backup-server-01.tar.gz        3.50GB
notes.txt                      4.88KB
old-disk (broken link)
                                     1/6

Enter go  Tab complete  Esc cancel
```

| # | Stage | Requirement | Check |
|---|---|---|---|
| P1 | 1 | It opens in the folder that was shown last in this run of `dropft`; if that folder is gone, in its nearest parent that exists; the first time in the home folder. | `LocalFilesTest`, `FilePickerTest` |
| P2 | 1 | The first line of the content is the full path of the folder. If it is too long, its start is cut. | `FilePickerTest` |
| P3 | 1 | Folders come before everything else, in every order. The columns are those of the table below; each can be sorted by. Default: by name. | `FilePickerTest` |
| P4 | 1 | Enter on a folder opens it. Enter on a file chooses it. | `FilePickerTest` |
| P5 | 1 | Space chooses the file or folder under the cursor. In the mode `FILE` a folder is not chosen and the message "Only a file can be chosen here" appears. | `FilePickerTest` |
| P6 | 1 | After a choice the picker closes and then calls `onChosen` with the absolute path. Esc closes it and calls nothing. | `FilePickerTest` |
| P7 | 1 | Backspace opens the folder above and puts the cursor on the folder that was left. At `/` the action is not available. | `FilePickerTest` |
| P8 | 1 | Windows: Backspace in the root of a drive opens the list of drives, with the path line `Drives` and the cursor on that drive. A drive is shown as `C:\`. Enter opens a drive. | `LocalFilesTest` on Windows; by hand |
| P9 | 1 | Ctrl+U shows and hides hidden files (`Files.isHidden`: names that start with a dot, on Windows the attribute). They are hidden at first. If the cursor has to go to a hidden entry (P7, P12), hidden files are shown. | `FilePickerTest` |
| P10 | 1 | Ctrl+F, Ctrl+O and Ctrl+R work as in every table; the filter looks at the name. In another folder the filter is empty and the cursor is on the first row, unless P7, P8 or P12 say otherwise; the order stays. | `FilePickerTest` |
| P11 | 1 | Tab turns the path line into a text field with the path of the folder and a separator at its end. In the list of drives the field is empty. Esc turns it back and nothing else changes. A dialog that opens above the picker meanwhile does not change the typed text. | `FilePickerTest` |
| P12 | 1 | Enter in the path field goes to the typed path: a folder is opened; for a file its folder is opened and the cursor is put on the file. Nothing is chosen by this. An empty text only closes the field. | `FilePickerTest` |
| P13 | 1 | A typed path may be relative to the folder that is shown, may start with `~` or `~/` for the home folder, and may be in double or single quotes. On Windows `D:` means `D:\`. | `LocalFilesTest` |
| P14 | 1 | Tab in the path field completes the last name to the longest start that all matching names share; case does not matter. If one folder matches, a separator is added. Unless exactly one name matches, a message says how many do: "3 matches". Names that start with a dot match only if a dot was typed. If the text was changed meanwhile, the result is dropped. | `LocalFilesTest`, `FilePickerTest` |
| P15 | 1 | Links are followed: a link to a folder is a folder, a link to a file is a file. Entries that cannot be used are listed with a note and cannot be chosen: `(broken link)`, `(no access)`, `(not a file)`. The message is "Cannot choose <name and note>". | `LocalFilesTest` on Linux |
| P16 | 1 | If a folder cannot be opened, the message of the last table of this section appears, and the folder that was shown stays with its cursor. If nothing was shown yet, the path line shows the folder that could not be opened, and the table shows `Error: ` and the message (T14); Backspace, Tab and Ctrl+R work. | `FilePickerTest` |
| P17 | 1 | While a folder is read, the status line shows "Reading... 3500  Esc stops", counting in steps of 500, and all keys work. Esc on the rows stops the reading and the folder that was shown stays; if nothing was shown yet, Esc closes the picker. Opening another folder also stops the reading. | `FilePickerTest` with a folder that is read slowly |
| P18 | 1 | A folder with 10,000 files can be opened, sorted, filtered and scrolled. | `FilePickerTest`; by hand |
| P19 | 1 | Names with spaces, Japanese, Chinese, emoji and control characters are shown and can be chosen. The chosen path is the real one, not the cleaned text. | `FilePickerTest` |
| P20 | 1 | An empty folder shows "The folder is empty". | `FilePickerTest` |
| P21 | 1 | Termux: if `~/storage` does not exist when the picker opens, the message "Run termux-setup-storage to see the files of the phone" appears. If it exists, it is an ordinary folder of links in the home folder. | `FilePickerTest` with `termux` set to true; by hand on a phone |

Columns, in the notation of `commands.md`:

| Column | Priority | Width | Cut | Text | Sorted by |
|---|---|---|---|---|---|
| Name | 0 | 20, and all that is left over | middle | the file name; a folder with `/` behind it; the note of P15 | the file name without case |
| Size | 1 | 9 | end | `CommonUtils.toDisplaySize` of `dropfile-common`, which the daemon uses too; nothing for a folder | the number of bytes |
| Modified | 2 | 16 | end | the time of the last change (K16) | time |

| Problem | Message |
|---|---|
| no permission (`AccessDeniedException`) | No permission to open <path> |
| the folder or file is gone (`NoSuchFileException`) | Does not exist: <path> |
| a path through a file (`NotDirectoryException`) | Not a folder: <path> |
| the text is not a path (`InvalidPathException`) | Not a valid path: <text> |
| anything else, for example a drive without a disk | Cannot open <path>: <reason> |

Design notes:

- The table of the picker uses the file name as the row id, so the cursor survives a refresh.
- The path line is a `Toolkit.textInput` while it has the focus, and a text with the same id otherwise. Its `TextInputState` is created when it gets the focus and dropped when it loses it to the table, not when a dialog covers it.
- Reading 10,000 files with their attributes took 0.6 s on Windows and 0.06 s on Linux. It runs on a background thread. The progress is reported with `BackgroundTasks.onUiThread`.
- A folder is read with one `DirectoryStream` and one `Files.readAttributes` per entry. An entry whose attributes cannot be read does not fail the whole folder (P15).

## 6. Dialogs

All dialogs are a `Toolkit.dialog`: a frame with the title, centered, at most 60 columns wide. On a narrow terminal they take the full width.

Question before an operation on rows:

```
dropft: connections share
  Alias                          Size      State   Id           Created
  invoice-1024.pdf               88.10KB   ok      fake00000006 2026-12-31 14:20
* invoice-1025.pdf               91.44KB   ok      fake00000007 2026-12-31 13:20


          ┌ share rm ────────────────────────────────────────────────┐
          │ Remove these files from the shared files? The files stay │
          │ on the disk.                                             │
          │ 4 in total, 3 hidden by the filter                       │
          │   Annual report for the board, fina…rsion 3 (signed).pdf │
          │   holiday photos 2026.zip                                │
          │   notes.txt                                              │
          │   invoice-1025.pdf                                       │
          │                                                          │
          │ [ No ]  [ Yes ]                                          │
          └──────────────────────────────────────────────────────────┘


Filter: invoice                                               4 marked  2/2 of 9

Enter no  Tab other button  Esc no
```

```
dropft: connections share
┌ share rm ────────────────────────────┐
│ Remove these files from the shared   │
│ files? The files stay on the disk.   │
│ 4 in total, 3 hidden by the filter   │
│   Annual report f…3 (signed).pdf     │
│   and 3 more                         │
│                                      │
│ [ No ]  [ Yes ]                      │
└──────────────────────────────────────┘

Enter no  Tab other button  Esc no
```

Result of an operation on several rows:

```
dropft: connections share
┌ share rm ────────────────────────────┐
│ 2 done, 1 failed                     │
│ Name                    Result       │
│ setup.exe               not found    │
│ invoice-1024.pdf        removed      │
│ notes.txt               removed      │
│                                  1/3 │
└──────────────────────────────────────┘
                                     1/9

Esc close
```

Error (the section behind it does not matter here):

```
dropft: connections share
  Alias                Size      State
┌ Error ───────────────────────────────┐
│ connections connect failed           │
│ Handshake client failed. Target      │
│ address is unreachable POST          │
│ http://192.0.2.10:18181/s/h          │
│                                      │
│ [ Close ]  [ Details ]               │
└──────────────────────────────────────┘
                                     1/9
Enter close  Esc close
```

| # | Stage | Requirement | Check |
|---|---|---|---|
| D1 | 1 | While a dialog is open, keys and pasted text go only to it, and the screen below gets no `tick`, so its rows do not move. The screen below stays visible around it; it is drawn with `element(false)`, without anything that could take the focus or a key. If a dialog opens another dialog, only the upper one is drawn, over the full screen. After a dialog is closed, the element that had the focus before has it again. | `TuiApplicationTest` |
| D2 | 1 | `ConfirmDialog` shows the question, then, if there is more than one name or a filter hides chosen rows, a line with the numbers: "12 in total, 3 hidden by the filter" (without the second part if nothing is hidden), then the first names, at most 5, and "and 7 more". On a low terminal fewer names are shown, but at least one. | `ConfirmDialogTest` at 40x12 and 80x24 |
| D3 | 1 | "No" has the focus when `ConfirmDialog` opens. The arrows, Tab and Shift+Tab switch between "No" and "Yes". Enter answers with the focused button, and the last line names that answer: `Enter no` or `Enter yes`. Esc answers No. No runs nothing. | `ConfirmDialogTest` |
| D4 | 1 | `ChoiceDialog` shows notes and options. Up, Down, PgUp, PgDn, Home and End move, Enter closes the dialog and gives the index of the option, Esc closes it and gives nothing. A list that does not fit scrolls and has a scroll bar. | `ChoiceDialogTest` |
| D5 | 1 | `ErrorDialog` shows what failed and the message, wrapped at words, with the buttons "Close" (focused) and "Details"; Left, Right, Tab and Shift+Tab switch between them. "Details" shows the stack trace in place of the message, every line of it in full, and then only "Close" is left. Up, Down, PgUp, PgDn, Home and End scroll the text. Enter on "Close" and Esc close the dialog. This is `--stacktrace` of the CLI. | `ErrorDialogTest` |
| D6 | 5 | `ResultDialog` shows "2 done, 1 failed" (only "3 done" if nothing failed) and a table without marks with the columns Name, cut in the middle, and Result, 12 wide; failures first, then by name. Enter on a row with a reason opens an `ErrorDialog` with it; what failed is the operation and the name: "ping http://192.0.2.10:18181". Esc closes. | `ResultDialogTest` |
| D7 | 5 | An operation on one row needs no `ResultDialog` in two cases. If it succeeded, a message says so: "share rm: notes.txt removed". If its request failed with a reason, the `ErrorDialog` of D6 opens at once. | `TableScreenTest` |
| D8 | 1 | Dialogs work at 40x12: the buttons are visible, long names are cut in the middle, long questions are wrapped. | tests of the dialogs at 40x12 |

## 7. Forms

`FormDialog` is a form in a dialog, with two buttons. The options of a CLI command are the fields of a form. The values are in the `FormField` objects that the section creates. The form draws its own fields and does not use the form of the Toolkit: the text field of the Toolkit cannot mask a password.

```
dropft: quickshare
┌ quickshare add ──────────────────────┐
│ /home/user/docs/photos               │
│ Single use                   [x]     │
│ Secure (ZIP with a password) [x]     │
│ Password                     ******* │
│                                      │
│ [ Add ]  [ Cancel ]                  │
└──────────────────────────────────────┘
                                     1/2

Enter add  Tab next  Esc cancel
```

```
dropft: connections trusted-out
  Address                   Peer
┌ connections connect ─────────────────┐
│ Address       192.0.2.30:18181       │
│ Connect with  < access key >         │
│ Access key    **************         │
│                                      │
│ [ Connect ]  [ Cancel ]              │
└──────────────────────────────────────┘
                                     1/2

Enter connect  Tab next  Esc cancel
```

```
dropft: connections trusted-out
  Address                   Peer
┌ connections connect ─────────────────┐
│ Address                              │
│ Connect with  < peer a42876e1bd2f >  │
│                                      │
│ [ Connect ]  [ Cancel ]              │
└──────────────────────────────────────┘

                                     1/2
Connected: 192.0.2.30:18181
Arrows change  Enter connect  Esc cancel
```

```
dropft: connections trusted-out
  Address                   Peer
  http://192.0.2.10:18181 +1 a42876e1b…
┌ connections connect ─────────────────┐
│ Connecting...                        │
│                                      │
│ [ Cancel ]                           │
└──────────────────────────────────────┘

                                     1/2

Enter cancel  Esc cancel
```

| # | Stage | Requirement | Check |
|---|---|---|---|
| F1 | 5 | A form shows its notes, a long one cut in the middle, then one line per field with the label on the left, a line for problems, and the buttons `[ <submit label> ]` and `[ Cancel ]`. The values stand in one column, one space after the label width that the form sets. | `FormDialogTest` |
| F2 | 5 | Tab goes to the next field and Shift+Tab to the previous one; both buttons are part of the round. Down and Up do the same, except in a choice (F5). Left and Right switch between the buttons. Enter in a text field or on a choice submits the form, on a yes/no field it changes the value like Space, on a button it presses it. The last line names what Enter and Space do on the focused element. | `FormDialogTest` |
| F3 | 5 | When a form opens, the field that its section names has the focus, or the submit button if it names none. | `FormDialogTest` |
| F4 | 5 | In a text field Left, Right, Home, End, Backspace and Delete edit the text. Pasted text loses its line breaks and other control characters; spaces stay. | `FormDialogTest` |
| F5 | 6 | Space changes a yes/no field; it shows `[x]` or `[ ]`. From stage 8: the four arrows change a choice; it shows `< option >`. | `FormDialogTest` |
| F6 | 6 | A field that is not visible is not drawn, gets no focus and is not checked. | `FormDialogTest` |
| F7 | 5 | Submitting checks the visible fields from top to bottom. The first problem is shown on the problem line, its field gets the focus, and nothing is sent. From then on the line shows the first problem that is left, and nothing when there is none. | `FormDialogTest` |
| F8 | 6 | A masked field shows `*` for every character. The value appears nowhere else. | `FormDialogTest` |
| F9 | 6 | The form gives exactly what was typed. A password is sent like that; the section removes spaces only from the ends of an address and of an access key. | `QuickShareScreenTest`, from stage 8 `ConnectFormTest` |
| F10 | 6 | After `showBusy` the text ("Connecting...") stands in place of the fields and "Cancel" is the only button. Enter and Esc close the form and run the given `cancel`, and the result of the work is dropped: no screen or message appears. The daemon may still finish it; the next refresh of the section then shows that. | `FormDialogTest`, `QuickShareScreenTest` |
| F11 | 6 | If the work fails, the error dialog appears above the form. The fields are back with all their values, so they can be corrected, and the submit button has the focus. | `QuickShareScreenTest` |
| F12 | 5 | Esc and "Cancel" close the form. Nothing is sent. | `FormDialogTest` |

## 8. Details and QR code

`DetailsView` shows the full values of one object in an element that draws and scrolls its own lines (the layout of V1 depends on the width, which is known only when it is drawn). `DetailsScreen` puts it above a table, `InfoScreen` makes a section of it.

```
dropft: connections share: details
Alias
Annual report for the board, final versi
on 3 (signed).pdf
Id       fake00000001
Size     2.41MB
State    ok
Path
/home/user/docs/Annual report for the bo
ard, final version 3 (signed).pdf

Esc back  ^G actions
```

```
dropft: quickshare: details
Link 1 of 2, wireless  http://192.0.2.10:18181/s/qs/fakeid000001
Password               fake-pass-word
Time left              9:41
 ▄▄▄▄▄▄▄   ▄    ▄▄  ▄▄ ▄▄▄▄▄▄▄
 █ ▄▄▄ █ ▄▀ ▄ ▀▄▀▄▀ ▀▄ █ ▄▄▄ █
 █ ███ █  █  █  ██▄▄▄█ █ ███ █
 █▄▄▄▄▄█ ▄ █▀█▀▄▀▄ █▀█ █▄▄▄▄▄█
 ▄▄▄ ▄▄▄▄█  ▀▄█▄▀██▀▀ ▄▄   ▄
  ▀ ▀▀▄▄ ▄▀▄██▀█ ▀██ ▄█▀▀▄▀▄▄█
 █▄▄▄▀▄▄▀█▀█▄▀█▄█▄███ ▀██ █ █▄
 █▀▀ ▄ ▄█ ▄█▀ ▀█ ▀▄    █▀ ▀▀▄█
 ▄█▄▄▄ ▄▄▀▄ ▀▄█▄▀██▀▀ ▀█ ▀▀ █▄
 ▄▀▄ ▀█▄  ████▀█ ▀▀█ ▄█▀▀ ▄▀▄█
 ▄▀▄▀▄▀▄ █ █▄▀▀█▄▄█▀▄▄███▄▀ ▀
 ▄▄▄▄▄▄▄ █ ▄▀ ▄  ▀██▄█ ▄ █▄▀██
 █ ▄▄▄ █ ██▄▀▄  ▀▄██▀█▄▄▄██
 █ ███ █ ▄▄ ██▀▄ █▄ ▀▄█  ██▄▀█
 █▄▄▄▄▄█ █  ▄▀▀█ ██▀ ██▄  █ █▄

Path                   /home/user/photos
Size                   1.12GB

Tab next link  Shift+Tab previous link  Esc back  ^G actions
```

The same link on a small terminal:

```
dropft: quickshare: details
Link 1 of 2, wireless
http://192.0.2.10:18181/s/qs/fakeid00000
1
Password       fake-pass-word
Time left      9:41
The QR code does not fit: it needs
31x16, there is 40x9
Path           /home/user/photos
Size           1.12GB

Tab next link  Esc back  ^G actions
```

| # | Stage | Requirement | Check |
|---|---|---|---|
| V1 | 4 | A value stands to the right of its label. All values start in the same column: 2 after the longest label, but at most 2 after a third of the width. If the label or the value does not fit that way, the label gets a line of its own and the value follows from the first column, cut at the width of the screen without a sign, so that the characters can be selected and copied. | `DetailsViewTest` |
| V2 | 4 | Up, Down, PgUp, PgDn, Home and End scroll. It never scrolls past the end. | `DetailsViewTest` |
| V3 | 5 | The details of a row are refreshed together with its table. If the row is no longer in the table, the last values stay and the status line says "No longer in the list". A row that was just made, such as a new link, does not count as gone before a load has brought it once. | `TableScreenTest` |
| V4 | 5 | Esc goes back to the table, with the cursor on the same row. | `TableScreenTest` |
| V5 | 6 | A QR code is made with error correction level L and a margin of 1, like `cli/util/ConsoleQrPrinter.java:14-60`, and drawn with half blocks in black on bright white, whatever the colors of the terminal are. | `QrCodeTest` (decodes the drawn code with zxing); by hand with a phone |
| V6 | 6 | If the code is wider or higher than the content area, nothing of it is drawn. Instead, wrapped at words: "The QR code does not fit: it needs 31x16, there is 40x9" (the size of the code, then the size of the content area). The address that it holds is always shown as text above it. | `DetailsViewTest`, `QuickShareScreenTest` |
| V7 | 4 | Labels, values and notes are cleaned like every other text (K13). | `DetailsViewTest` |
| V8 | 6 | A note is a sentence without a label. It is wrapped at words. | `DetailsViewTest` |

Sizes of the QR code in columns x lines, for the length of the text in bytes: up to 53: 31x16; up to 78: 35x18; up to 106: 39x20; up to 134: 43x22; up to 154: 47x24. A link of the local network has about 45 characters. The content area is the terminal without 3 lines, so a local link needs 19 lines and 31 columns.

## 9. Not planned

- Mouse support, themes and CSS, tabs and split panes, a command line inside the TUI.
- Other languages than English, shortcuts for other keyboard layouts, and shortcuts on printable characters.
- Copying with a key (OSC 52): not all terminals allow it, and the selection of the terminal does it.
- Creating, renaming and deleting files in the picker.
- Remembering filter, order and folder after the end of `dropft`.

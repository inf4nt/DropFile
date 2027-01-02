# Spec: `dropft`, the terminal interface of DropFile

Status: in progress (2026-12-31, revised 2027-01-01). Implemented through stage: 11 of 12.

`dropft` is a second client of the daemon next to `dropf`. It stays open, refreshes itself, and the user picks rows, files and peers instead of typing ids and paths. It can do everything that `dropf` can. It is a new Maven module, `dropfile-tui`: a Spring Boot application like `dropfile-cli`, whose screens are built with the Toolkit of the library TamboUI. It talks to the daemon only through `/api/*`.

These files are written for somebody who knows only this repository. They were checked against commit `12abe471`.

## 1. Reading order

| # | File | What is in it | When to read it |
|---|---|---|---|
| 1 | this file | order, stages, how to verify, open questions, risks | first |
| 2 | [architecture.md](architecture.md) | modules, classes with signatures, threads, errors, secrets, what is known about TamboUI, decisions and rejected options | before stage 1, completely |
| 3 | [implementation-plan.md](implementation-plan.md) | rules for every stage; per stage what to do, requirements, tests, checks by hand | sections 1 to 3 before stage 1, then the section of the stage |
| 4 | [components.md](components.md) | frame, keys, table, file picker, dialogs, forms, details, with mock-ups | the sections that the stage names |
| 5 | [commands.md](commands.md) | every CLI command: screen, key, request, texts, errors | the sections that the stage names |
| 6 | [build-and-launch.md](build-and-launch.md) | poms, jar, archives, launchers, settings, Docker, install scripts, documents | sections 1 to 3 before stage 1, all of it before stage 11 |

Conventions:

- Requirements have a letter and a number: A architecture, K frame, text and keys, T table, P file picker, D dialogs, F forms, V details, C commands, B build. The column "Stage" says when a requirement is implemented, the column "Check" how it is checked.
- A name with a stage number (class, file, property, test) does not exist before that stage.
- Texts in quotes are exact. Mock-ups are exact to the character, except for empty lines that were left out.
- "Not checked" marks what nobody has tried yet, with the stage that has to try it.

## 2. Stages

| Stage | Result |
|---|---|
| 1 | Prototype on a real terminal: a table that refreshes itself, and the file picker |
| 2 | Library `dropfile-client`; `dropf` uses it and does not change for its users |
| 3 | Settings, state of the daemon, menu, starting the daemon |
| 4 | Calls to the daemon, sections that refresh themselves, `daemon` |
| 5 | `connections share`: the first section with table, forms and results |
| 6 | `quickshare` with password and QR code |
| 7 | `connections access` |
| 8 | `connections trusted-out`, `connections current`, `connect` |
| 9 | `connections browse`, `connections download` |
| 10 | `connections trusted-in`, `connections discovery`, `connections traffic` |
| 11 | Launchers `dropft`, release archives, install scripts, Docker, documents |
| 12 | Check of the whole |

Stage 1 is larger than a usual prototype, because its table and picker are the final ones. It has four steps, and the terminals can be tried after the first of them.

## 3. How to verify a stage

```
/verify-tests --base <commit before the stage>
/verify-spec specs/tui/architecture.md specs/tui/components.md specs/tui/commands.md specs/tui/build-and-launch.md --base <commit before the stage>
```

Always give the paths and the base. Without them the skill compares with the commit that added these files, which is right only for stage 1.

The reviewer of `/verify-spec` reports every name that does not exist as a blocker, also when a text calls it planned. Before stage 12 that includes everything of the later stages. So:

- A finding about a name or a requirement whose stage number is larger than the one in the status line is expected. List it as "later stage" and go on.
- Every other finding has to be fixed before the stage is finished.
- After stage 12 there are no expected findings.

When a class, a signature or a text turns out different, change the specification in the same change, so that it always describes the code as it is.

## 4. Choices inside the requirements

The maintainer gave the requirements for `dropft` and decided five things about the way (`architecture.md`, section 1): Spring Boot, the Toolkit without static imports, no start-up cache for now, English texts with actions on Ctrl combinations, and Termux as a platform that works. All of this can be done with TamboUI 0.7.0. Where there was room, or where the literal wording would do harm, this was chosen:

| Topic | Choice | Reason |
|---|---|---|
| Confirmation | `shutdown` asks too, although `dropf` does not | It stops downloads and drops access keys and links. |
| Keys | Filter is Ctrl+F and the list of actions Ctrl+G; no printable character is a key | Actions are combinations with Ctrl, and a path or a password can hold every character. |
| Actions without a key | `shutdown`, `cache-reset` and `gc` are only in the list of actions | They are rare, and few combinations reach every terminal (`components.md`, section 3). |
| Quitting | Ctrl+Q and Ctrl+C do the same. They ask only while files are being added, and pressed again in that question they quit at once. | Work is not lost by accident, and there is always a way out. |
| Enter in a form | It submits from a text field or a choice. On a yes/no field it changes the value, like Space. | The Toolkit uses Enter there itself. |
| `--live` | 1 to 10 seconds, depending on the section (`commands.md`, section 3); none under a dialog; pause after 20 minutes without a key | `quickshare ls` walks shared folders, `browse` goes through the tunnel, and endless polling would keep the daemon from its idle shutdown. |
| Width 40 | Below 40x12 only a message is drawn | Dialogs with a question, a name and two buttons need 12 lines. |
| Menu | A plain list without order, filter and marks | It has 12 entries. |
| Names in a question | At most 5, fewer on a low terminal | The buttons have to stay visible. |
| Marks | A mark goes away with its row | An operation must not act on rows that the user no longer sees. |
| Structure as in the CLI | `connect`, `ping`, `reconnect` and `disconnect` are actions in `trusted-out`, `current` and `discovery`, not sections | They need a peer, and a peer is a row there. |
| Options as form fields | Options that only shape typed output have no field (`commands.md`, section 17) | `--limit`, `--qrcode`, `--qrcode-type`, ids of `browse ls` |
| `share add --timeout` | The field starts with 10 minutes | Without a value the client gives up after 70 seconds and says nothing useful, while a large file needs longer. |
| Secrets | Access keys and quickshare passwords are shown only in details | They would be on the screen all the time in a table. |
| Times | Local time | `dropf` prints UTC without saying so. |
| Mouse | Not captured at all | The selection of the terminal then works, and it is the way to copy an id or a link. |
| Banner and logging | Switched off in the jar, not in the settings file as for the CLI | A file in `conf/` replaces the one in the jar; without these keys it would bring both back into the picture. |

## 5. Open questions

Work can start without the answers. The default holds until the maintainer decides.

| # | Question | Default | What the other answer means |
|---|---|---|---|
| 1 | Should `shutdown` ask? | Yes | One dialog less in `DaemonScreen`. |
| 2 | Is 10 minutes the right start value for the timeout of `share add`? | Yes | Another number, or an empty field as in the CLI. |
| 3 | Local time or UTC as in the CLI? | Local time | One constant in `Times`. |
| 4 | Should `dropft` be in the Docker image? | Yes, with a wrapper like the one of `dropf` | `docker/Dockerfile` and the wrapper drop out of stage 11. |
| 5 | Should the reviewers of `/verify-spec` learn about this work: the column "Stage", and the settings file of `dropfile-tui`? | No, section 3 says how to read the report | A change of `.claude/agents/spec-reviewer.md` and `.claude/skills/verify-spec/SKILL.md` (section 3 gets shorter), and of `.claude/agents/docs-reviewer.md:28-30`, which names the applications whose commands and settings it compares with the documents. |
| 6 | Should `dropft` start faster? The numbers are in `architecture.md`, section 2.2. | No: the first frame comes after 0.88 s, or 2.5 s on a single core. Decide after the time on a phone is known (stage 1 or 11). | One of three, or several: the JVM option `-XX:TieredStopAtLevel=1` in the launchers (one line; the code that runs longer is then less optimized, and how the picker feels with 10,000 files was not tried); the jar unpacked in the release archives (a folder of libraries beside it); a start-up cache of the JVM, which the maintainer has postponed. |

## 6. Risks

| Risk | What is done about it |
|---|---|
| TamboUI is young: version 0.7.0, called experimental by its authors, with open issues for Windows (669, 220). | The version is pinned. Settings, daemon calls and `dropfile-client` do not use the library. Stage 1 tries it in real terminals, before most of the work is done. |
| Besides Termux, which works, it was tried in the Windows pseudo console and in Alpine only. Windows Terminal, the classic console, macOS, a desktop Linux and SSH are open, and the Spring Boot jar of these files was run on Windows only. | Step 1.4 of the plan. Two backends, and a setting that chooses one. |
| A terminal, tmux, an editor or a browser can keep a combination with Ctrl for itself. | Combinations that are known for that are not used. Every action is also in the list of actions, and there are three ways to quit. |
| The start is slower than that of a program without Spring, and on a phone it was not measured. | Open question 6. |
| Terminals disagree about the width of emoji and some other characters. | Joiners and variation selectors are dropped; a row can still be one column off, but not the rows below it. |
| On a very slow connection an arrow key can arrive as Esc and letters, and Esc closes a form. With the second backend on Windows, a line break in pasted text acts as Enter. | Nothing in the TUI; both are limits of the library (`architecture.md`, section 9.4). |
| The launchers of `build-and-launch.md`, section 5, were written but never run. | Stage 11 tests them. |
| `dropfile-cli` has no tests, and stage 2 moves its client. | New tests for the client, and a list of commands to compare before and after. |
| The TUI trusts whatever answers on the daemon port, like the CLI (`AUDIT.md` 5.1). | Not solved here. The fix of `BACKLOG.md` item 6 goes into `dropfile-client` and then covers both clients. |
| Other planned work, such as a desktop application, changes the release files, CI and the root `README.md` too. | Stage 11 touches those files late and in one step; whoever comes second adapts. |

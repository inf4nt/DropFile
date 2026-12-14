# Spec: `download kill` and `kill-all` stop a download and remove its file

Status: implemented (documentation and command descriptions). No behavior change in the daemon.

## 1. Context

`AUDIT.md` finding 4.1 reports that `dropf connections download kill` and `kill-all` delete completed downloads, and, through a stale history entry, a foreign file with the same name. The audit proposes keeping completed files.

This spec records the opposite decision: the behavior is intended, and the documentation and the command descriptions must say so.

Reasoning:

- A download cannot be resumed. A stopped download has no use, so there is nothing to keep: the operation either completes or is discarded.
- `kill` and `kill-all` are the only way to remove an entry from the download history. Removing the entry and removing the file are one operation, so the history never points at a file that is gone or that no longer belongs to it.
- The user who wants to keep a file simply does not kill its operation.

## 2. Decision

`kill` and `kill-all` stop a download and remove the file it produced. If the download has already completed, the daemon still tries to delete the file. The entry is removed from the download history in both cases.

## 3. Requirements

| # | Requirement |
|---|---|
| K1 | `kill <ids>` stops the matching running downloads, removes their entries from the download history (`download.entries.json`) and tries to delete `destinationFile` of every removed entry, whatever its status (`DOWNLOADING`, `COMPLETED`, `ERROR`, `STOPPED`). |
| K2 | `kill-all` does the same for every running download and every history entry. |
| K3 | Data of an unfinished download is written to a temporary file. The download procedure deletes it when it ends or is stopped, and the startup cleanup deletes the leftovers of unfinished entries. The final file appears only when the download completes. So for an unfinished download `kill` leaves no file behind. |
| K4 | A path that exists and is not a regular file is not deleted. The error is logged and the other entries are still processed (`deleteFilesBatch`). |
| K5 | The daemon code does not change. The CLI descriptions change to say that the file is removed: `kill` has `description = "Kill(stop and remove file) download processes"`, `kill-all` has `description = "Kill(stop and remove file) all download processes"`. |
| K6 | The README documents the use cases of both commands, including that completed files are deleted too and that there is no other way to clear the history. |
| K7 | `AUDIT.md` closes 4.1 as "documented, behavior is intended". |

Out of scope: a `--delete-files` flag, keeping completed files, resuming a download, a trash folder, checking that the file at the path is the one the operation created.

## 4. Design

No code path changes. `FileDownloadOrchestrator.kill` and `killAll` already behave as K1 to K4 require (`FileDownloadOrchestrator.java:204-288`).

Known consequence, accepted: if a completed file was deleted by hand and another file with the same name was put in its place, `kill` of the old operation deletes the new file. The documentation says that `kill` removes whatever is at the destination path of the operation.

## 5. Tasks

1. Change the `description` of `DownloadKillCommand` and `DownloadKillAllCommand`.
2. README: add the use cases to "Sharing and downloading".
3. `AUDIT.md`: close 4.1 (tracker, finding status, checklist entry).
4. Run `mvn clean verify`, then `/verify-spec`.

## 6. Tests

No new tests: the behavior is not changed. The existing tests stay green. A regression test for K1 to K4 (an orchestrator with a mocked `FileDownloadStore`) is not part of this change.

## 7. Documentation

- `README.md`, "Sharing and downloading": the use cases of `kill` and `kill-all`.
- `AUDIT.md`: 4.1 is closed by documentation.

## 8. Run results

- `mvn clean verify` on the whole repository: exit code 0, 416 tests, 0 failures, 0 errors, 0 skipped.
- `/verify-spec`: spec-reviewer PASS, docs-reviewer PASS. The one minor note (`AUDIT.md` still described the old CLI text in the present tense) is fixed.
- Not run by hand: `dropf connections download kill` against a real daemon.

---
name: break-finding
description: Check whether a finding from AUDIT.md, or a new attack idea, really happens against a real build. finding-confirmer checks the code and fixes the success criterion, finding-breaker attacks and leaves a reproduction script, finding-confirmer re-runs that script independently. With no target, finding-breaker runs its full attack catalog. Use when the user asks to reproduce, confirm or break a finding, or types /break-finding.
argument-hint: "[finding number | scenario] [--base <commit>]"
---

# break-finding

Answers "does this actually happen?" by running it against a real build, not by reasoning about the code.
A named finding goes through three separate agents' runs, so no run confirms its own conclusion:

```
1. finding-confirmer  precheck   reads the code, writes the success criterion
2. finding-breaker               attacks, leaves repro/repro.sh
3. finding-confirmer  confirm    re-runs the script in a fresh copy, without seeing the report of step 2
```

Agents do not call each other: the main conversation runs the steps and passes on only what is listed here.

## Steps

1. **Find the target.** A finding number from `AUDIT.md`, a free-text attack idea, or nothing ("attack the
   tunnel", "run the full sweep"), which means the catalog (see "Catalog run" below). For a number, pass the
   entry's Where/Problem/Scenario/Access needed verbatim, not a paraphrase, and without its Status.
2. **Pick the base commit.** `--base <commit>` if given (check it with
   `git rev-parse --verify <commit>^{commit}`): the run then uses that commit alone. Otherwise `HEAD` plus the
   uncommitted and untracked files, so a fix just written is what gets tested. Tell all three runs which of
   the two it is.
3. **Precheck.** Agent `finding-confirmer`: `mode: precheck`, the finding text, the base commit.
   On `STOP`, show the user the reason and evidence and ask whether to run anyway; do not drop the finding on
   your own. On `PROCEED`, tell the user the success criterion before the run.
4. **Break.** Agent `finding-breaker`: the finding text, the base commit, the success criterion, and a new
   scratch directory `<scratchpad>/break-<finding>-<short hash>` (do not create it yourself). Do not pass your
   own opinion or your own list of attacks, and do not pass the precheck's code path.
5. **Confirm.** Create a second new directory `<scratchpad>/confirm-<finding>-<short hash>` and copy only
   `repro/` into it, without `repro/out/`. Agent `finding-confirmer`: `mode: confirm`, the success criterion,
   the base commit, that directory. Pass nothing from the breaker's report.
   Run this step for a `Not reproduced` result too.
6. **Check the reports.** `git status --short` is the same as before the run. Every status has evidence. Look
   at the raw evidence behind the confirmer's verdict yourself.
7. **Update `AUDIT.md`**, in the main conversation; no agent edits it.
   - `Reproduced` only when the breaker reproduced it **and** the confirmer says `CONFIRMED`.
   - `NOT CONFIRMED`, `SCRIPT INVALID` or `HARNESS ERROR` after a reproduction: not reproduced independently;
     say so to the user with both sides' evidence, and do not write `Reproduced`.
   - A result that was not reproduced is recorded with its conditions; it does not prove the problem is absent.
   - Then run `/verify-audit` on the edited lines.
8. **Tell the user** both verdicts, the criterion, and the command that runs the script again. The script lives
   in the scratchpad, which a cleanup can delete; offer to move it somewhere durable.

## Fix check

Run steps 4 and 5 against the commit before the fix, then run the same confirmed script against the fixed
base. "Fixed" means the script succeeds before and fails after. A script that fails on the unfixed base has
tested the wrong thing, or the finding is wrong.

## Catalog run

With no target there is nothing to precheck: run `finding-breaker` alone with the base commit and a scratch
directory. It is long and expensive, so run it only when asked (a protocol change is the natural trigger).

- Check that every category of the agent's list (crypto/envelope tampering, protocol/command confusion, the
  OOM sweep, multicast, quickshare, accepted-by-design) has at least one row, or a reason for skipping it.
- A row that reproduced something is a candidate finding: run steps 3 to 5 on it before it goes into
  `AUDIT.md`.
- An **ESCALATION BEYOND ACCEPTED SCOPE** row must reach the user: what was accepted, what was observed, the
  evidence. Do not dismiss it by citing the acceptance, and let the user decide.

## Rules

- The agents build and run only inside their scratch directories, by default in capped Docker containers; the
  real working tree is read-only to them.
- Do not commit or push as part of this skill.
- A finding that needs a hostile local user needs the two-user Docker harness.
- The attack catalog lives in `.claude/agents/finding-breaker.md`; update it there.

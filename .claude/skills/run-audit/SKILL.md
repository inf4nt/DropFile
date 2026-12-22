---
name: run-audit
description: Run a new audit pass to find candidate security/resource findings AUDIT.md does not already have, using Opus at maximum reasoning effort. Presents candidates for the user to accept before anything is added to AUDIT.md, then fact-checks the added text with verify-audit. Use when the user asks to extend, refresh or re-run the audit, or types /run-audit.
argument-hint: "[area to focus on]"
---

# run-audit

The three-piece workflow this skill is part of:

1. **Build** -- this skill. Finds new candidate findings by reading the code (`security-auditor`).
2. **Check** -- `/verify-audit`. Confirms every file, class, endpoint, property and commit the audit cites
   actually exists (`audit-fact-checker`).
3. **Reproduce** -- `/break-finding`. Actually drives a candidate or existing finding against a real running
   build, inside Docker (`finding-breaker`).

Running `/run-audit` only does step 1 and asks before touching `AUDIT.md`. It does not reproduce anything
and does not fix anything; a candidate finding stays a candidate (`Confirmed by code` or `Assumption`, never
`Reproduced`) until `/break-finding` is run on it separately.

## Steps

1. **Find the scope.** An area name from the argument (a module, a protocol path, a class), or "the whole
   repository" with none. Note the current commit (`git rev-parse --short HEAD`) -- the new pass, if any
   findings are added, is dated and committed against this commit.
2. **Run the reviewer** with the Agent tool, `subagent_type: "security-auditor"`, `model: "opus"`,
   `effort: "max"` -- always pass both explicitly for this skill; the user has asked for this specific
   combination for audit work. Prompt: the scope from step 1, nothing else. Do not tell it what you already
   suspect, and do not pass it your own reading of the code.
   If the agent cannot be found, stop and tell the user that `.claude/agents/security-auditor.md` is missing.
3. **Check the report before you use it.**
   - `git status --short` must be unchanged before and after (the agent is read-only).
   - For each reported "Already covered" and "Accepted by design" item, spot-check at least one that it is
     really the same thing, not a near-miss the agent waved away.
4. **Present every new candidate to the user before adding anything.** Severity, scope and whether a
   trade-off is really new or just a restatement of an accepted one are judgment calls the maintainer makes,
   not this skill. Show each candidate's full block (Where/Problem/Scenario/Access needed/Attacker
   gains/CWE/Fix direction) and ask which to add, which to drop, and which need wording changed first.
5. **Add only the accepted candidates to `AUDIT.md`**, in its existing format and numbering (continue the
   last used number per severity area, or open a new area if none fits), update the Tracker counts, and note
   the pass's date and base commit next to the new entries the way the existing two passes are dated.
6. **Run `/verify-audit`** scoped to just the lines you added, before committing. Fix anything it flags.
7. **Offer `/break-finding`** on the highest-severity new finding, so it does not sit as "Assumption" longer
   than needed -- but do not run it without the user's go-ahead, since it builds and runs the project.
8. Run `mvn clean verify` (documentation-only changes should not affect the build, but the project's own
   rule is to verify before every commit) and report the result. Commit only if the user asks.

## Rules

- The reviewer only reads; it never edits `AUDIT.md`, runs the application, or touches Docker. All edits to
  `AUDIT.md` are made by the main conversation, after the user has seen and accepted each candidate.
- Never add an "accepted by design" item as a new finding, and never re-open backward compatibility or
  migrations as a question -- `CLAUDE.md` already settled both.
- Do not skip step 6. A newly added finding is exactly the kind of text that can cite a wrong path or
  endpoint, as already happened once in this project.

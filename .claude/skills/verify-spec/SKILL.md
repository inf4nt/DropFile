---
name: verify-spec
description: Verify a finished implementation against its spec in specs/ and check that README.md, CLAUDE.md and development/README.md are still true. Runs two independent read-only reviewers (spec-reviewer and docs-reviewer) in parallel and merges their reports. Use as the final step after implementing or changing a spec, or when the user types /verify-spec.
argument-hint: "[specs/<name>.md ...] [--base <commit>]"
---

# verify-spec

Gives independent feedback on finished work. The reviewers start with a clean context, so their result does not depend on what this conversation believes.

## Steps

1. **Find the base commit and the spec.**
   - Arguments: zero or more spec paths, and an optional `--base <commit>`.
   - The **base commit** is the point the work started from. Never compare against `main`: the branch can hold unrelated commits.
     Pick it in this order:
     1. `--base <commit>` if given (check it with `git rev-parse --verify <commit>^{commit}`).
     2. The parent of the commit that first added the spec:
        `git log --diff-filter=A --format=%H -- <spec>`, take the last line (the oldest commit), then use `<that commit>^`.
        With several specs that give different commits, use the oldest one for the shared change list and say so in the report.
     3. If the spec is not committed yet (untracked or only staged), use `HEAD`.
     4. If none of this works (for example the spec was added in the root commit), ask the user for a base commit.
   - Spec paths: use the given arguments. With none, take the specs in `specs/` that are uncommitted or changed since the base commit
     (`git status --short specs/` and `git diff --name-only <base> -- specs/`).
     With several specs, run the reviewers for each; with none, ask the user which spec to verify.
   - Confirm that each spec file exists before going on.

2. **Collect context for the reviewers.** Run `git status --short` and `git diff --stat <base>` (the working tree against the base commit,
   so uncommitted changes are included) to get the list of changed files. Do not summarize or judge the change; only pass the list on.
   Tell the user which base commit was used (short hash and subject).

3. **Run both reviewers in the same turn, in parallel**, with the Agent tool:
   - `subagent_type: "spec-reviewer"`. Prompt: the spec path, plus "Base commit: <hash>. Changed files: <list>".
   - `subagent_type: "docs-reviewer"`. Prompt: the spec path, "Base commit: <hash>", the list of changed areas, plus "Check the whole documentation set".
   Do not add your own opinion about whether the work is correct, and do not tell the reviewers what to conclude. If a reviewer cannot be found,
   stop and tell the user that the agent file in `.claude/agents/` is missing.

4. **Merge the reports** into one answer:

   ```
   ## verify-spec: <spec path>
   Overall: PASS | FAIL
   - spec-reviewer: <verdict>
   - docs-reviewer: <verdict>

   ### Must fix (blocker / major)
   <numbered list: source reviewer, problem, evidence, required change>

   ### Should fix (minor)
   <numbered list>

   ### Unverified
   <items that need a command or manual check, with the command>
   ```

   Overall is PASS only when both reviewers return PASS. Keep the reviewers' evidence (`path:line`); do not drop findings because they seem unimportant.

   **Blocking rule: documents name only code that exists.** Specs and documentation describe the current state. If either reviewer reports a file, class, method, property, command, endpoint or test named in a document that does not exist in the working tree, Overall is FAIL, each of them is a "Must fix" item (put them first), and the work is blocked: do not report it as done, do not move to other work, and do not offer a commit message until they are fixed. There are no exceptions: a name that does not exist is an error also when the text calls it removed, replaced, experimental, planned or out of scope. Fix it by rewriting the text to describe the final state, or without the missing identifier, or by creating the artifact if the document requires it, then run this skill again. Do not add "before and after" notes to a spec to explain what was tried.

5. **Fix and re-run.** Fix the "Must fix" items in the code, tests, documentation or spec (in English, as the repository requires),
   then run this skill again. Repeat until Overall is PASS. Do not mark the work done while any Must fix item is open,
   and do not argue a finding away without evidence from the code. If you believe a finding is wrong, show the `path:line` that proves it and tell the user.

## Rules

- The reviewers only read. All edits are made by the main conversation, never by the reviewers.
- Do not run the reviewers' checks yourself in place of them, and do not skip the second run after fixes.
- Run the build (`mvn clean verify`) only for items a reviewer lists under "Unverified" that need it, and report the real result.
- Do not commit or push as part of this skill.

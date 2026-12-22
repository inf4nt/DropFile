---
name: verify-audit
description: Check that AUDIT.md's concrete facts (file paths, classes, endpoints, config properties, commit hashes, internal cross-references) actually exist in the repository, the way they are described. Runs the read-only audit-fact-checker agent. Use after editing AUDIT.md, before committing it, or when the user types /verify-audit.
argument-hint: "[finding number | line range] [--base <commit>]"
---

# verify-audit

AUDIT.md accumulates citations over many editing sessions: file paths, line numbers, class and method names,
HTTP endpoints, config property keys, commit hashes, cross-references to other findings. Any of these can go
stale or simply be wrong -- a path that was renamed, an endpoint that was never real, a commit that was never
made. This skill answers one narrow question: **does every concrete fact AUDIT.md cites actually exist, the
way it is described?** It does not re-judge severity, CWE classification, or whether a reproduction really
happened as narrated -- only whether the artifacts it points at are real.

## Steps

1. **Find the scope.**
   - A finding number (e.g. `9.1`) or a line range, if given: locate that section in AUDIT.md.
   - `--base <commit>`, if given: only facts introduced or changed in `git diff <commit> -- AUDIT.md` need
     checking, but tell the agent to re-check the rest of the section they sit in too, since a fact can be
     wrong even when the line that states it was not the line just edited.
   - With neither: check the whole file.
2. **Run the reviewer** with the Agent tool, `subagent_type: "audit-fact-checker"`. Prompt: the scope from
   step 1 (or "the whole file"), and nothing else -- do not tell it what you believe is true or false, and do
   not pass it your own prior investigation of any specific claim.
   If the agent cannot be found, stop and tell the user that `.claude/agents/audit-fact-checker.md` is missing.
3. **Check the report before you use it.**
   - `Real tree unchanged: yes` is required. If it is not, stop and show the difference to the user.
   - Spot-check at least one finding and one "Unverifiable (empirical)" entry yourself, so you know the
     report is grounded and not guessed.
4. **Report to the user:**

   ```
   ## verify-audit: <scope>
   Overall: PASS | FAIL
   - facts checked: <count>, confirmed: <count>, wrong/missing: <count>

   ### Must fix (cited fact does not exist, or exists but contradicts the claim)
   <numbered list: AUDIT.md:line, the claim, what the agent searched for, the real state, the correction>

   ### Unverifiable (empirical, not checked)
   <list, so the maintainer knows these were not silently approved>

   ### Unverified
   <anything the agent ran out of budget for>
   ```

   Overall is PASS only when "Must fix" is empty.
5. **Fix and re-run.** Correct each wrong fact in AUDIT.md directly (never soften it to vague prose just to
   avoid the finding; state the real path/endpoint/property instead). Re-run this skill until PASS.

## Rules

- The reviewer only reads; it never edits AUDIT.md, runs the application, or touches Docker. All edits are
  made by the main conversation.
- Do not argue a finding away without evidence (`path:line` that proves the citation is in fact correct).
  If you believe the agent is wrong, show that evidence to the user before dismissing the finding.
- Do not use this skill to judge whether a measured number (timing, memory, byte count) is plausible --
  that needs re-running the measurement (`finding-breaker`, or by hand), not fact-checking.
- Do not commit or push as part of this skill.

# break-finding

Answers "does this actually happen?" by trying to trigger a security or resource finding against a real build of DropFile, instead of reasoning about it from code. Use it to confirm a finding from `AUDIT.md` before trusting its status, to test a new, not-yet-written-down attack idea, or to check that a fix really closes the attack it names.

## Steps

1. **Find the target.**
   - A finding number from `AUDIT.md` (for example `8.1`), or a free-text attack idea the user describes.
   - If a number is given, read that entry's Where/Problem/Scenario/Access needed in the current `AUDIT.md` so the agent gets it verbatim, not a paraphrase.
2. **Pick the base commit.** `--base <commit>` if given (check it with `git rev-parse --verify <commit>^{commit}`); otherwise `HEAD`, so a fix just written in the working tree is what gets tested, not the committed state.
3. **Prepare the scratch directory.** A new, empty directory under the session scratchpad (an absolute path outside the repository), for example `<scratchpad>/break-<finding>-<short hash>`. Do not create it yourself; the agent builds the copy into it.
4. **Run the reviewer** with the Agent tool, `subagent_type: "finding-breaker"`. Prompt: the finding's text (or the free-text scenario), the base commit, and the scratch directory path. Do not tell the agent what the result should be, and do not add your own opinion about whether the finding is real.
   If the agent cannot be found, stop and tell the user that `.claude/agents/finding-breaker.md` is missing.
5. **Check the report before you use it.**
   - `Real tree unchanged` must be `yes`. If it is not, stop, show the difference to the user, and do not continue.
   - Every claimed status (Reproduced / Partly reproduced / Not reproduced / Confirmed by code only) must have an Evidence line next to it. A status with no evidence is not usable — ask the agent to re-run with evidence, or say so to the user.
6. **Update `AUDIT.md` yourself**, in the main conversation — never let the agent edit it. For an existing finding, update its Status line with the new evidence (and tick the tracker only if the finding's fix was being tested and the attack failed). For a new attack idea that reproduced, add it as a new finding in the existing format (Where/Problem/Scenario/Access needed/Attacker gains/CWE/Status/Fix direction) before it is lost.
7. **For a fix check:** run this skill twice on the same scenario — once against the commit before the fix (`--base <pre-fix commit>`) and once against the current working tree (default base, `HEAD`) — and compare. The attack succeeding on the first run and failing on the second, with the same scenario and evidence shape, is what "fixed" should mean; a `Not reproduced` on an unfixed base is a sign the harness tested the wrong thing, not that the finding was wrong.

## Rules

- The agent builds and runs things, but only inside its scratch directory; the real working tree is read-only to it, exactly like `test-gap-reviewer`'s sandbox rule in `verify-tests`.
- Do not commit or push as part of this skill.
- Do not argue a `Not reproduced` result away without evidence of your own. If you believe the harness tested the wrong scenario, say why in one sentence and either fix the prompt and re-run, or tell the user.
- A finding that needs a hostile local user, a shared-write directory, or OS-level separation needs the two-user Docker harness, not the single-daemon one — don't accept a single-account "reproduction" of a multi-user claim.
- This complements `verify-tests` (are the tests good enough to catch a wrong fix) and `verify-spec` (does the implementation match a spec): `break-finding` is about whether an attack actually works against a running build, before or after the fix.

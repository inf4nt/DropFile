---
name: verify-tests
description: Check that the tests of a finished change really notice a wrong implementation. Runs the read-only-for-the-repo test-gap-reviewer agent, which breaks the changed code in a throw-away copy (PIT mutation testing plus hand-made mutations) and reports what no test catches. Use after you have written the change and its tests, before a commit, or when the user types /verify-tests.
argument-hint: "[--base <commit>] [path/to/Changed.java ...]"
---

# verify-tests

Answers "are all cases really covered?" by trying to break the code. A passing test suite only proves that the tests agree with the code; this skill proves that they would disagree with wrong code.

## Steps

1. **Find what changed.**
   - `--base <commit>` if given (check it with `git rev-parse --verify <commit>^{commit}`); otherwise `HEAD`, so the uncommitted work is what is reviewed.
   - Changed files: the given paths, or `git status --short` and `git diff --name-only <base>`. Keep only production code under `src/main` and the test classes next to it (`src/test`); say which tests belong to which class. Skip files that have no logic (constants, DTO records, documentation).
   - If nothing is left, tell the user there is nothing to verify.
2. **Prepare the sandbox path.** Use a new empty directory under the session scratchpad (an absolute path outside the repository), for example `<scratchpad>/verify-tests-<short hash>`. Do not create it yourself; the agent copies the files into it.
3. **Run the reviewer** with the Agent tool, `subagent_type: "test-gap-reviewer"`. Prompt: the base commit, the changed files grouped by class with their test classes, and the sandbox path. For several unrelated classes, run one reviewer per module in parallel (separate sandboxes). Do not tell the reviewer what to conclude, and do not add your own opinion about the quality of the tests.
   If the agent cannot be found, stop and tell the user that `.claude/agents/test-gap-reviewer.md` is missing.
4. **Check the report before you use it.**
   - `Real tree unchanged` must be `yes`. If it is not, stop, show the difference to the user and do not continue.
   - Spot-check at least one KILLED and one SURVIVED row by repeating the mutation yourself in the sandbox, so you know the reviewer's table is real.
5. **Merge into one answer:**

   ```
   ## verify-tests: <classes>
   Overall: PASS | FAIL
   - mutants: <killed>/<total>, PIT: <counts or not available>

   ### Test gaps (must add)
   <numbered list: mutation, scenario, test to add>

   ### Scenario gaps
   <numbered list>

   ### Equivalent survivors (no test needed)
   <one line each, with the reason>

   ### Unverified
   <items with the command>
   ```

   Overall is PASS only when there is no GAP and no major scenario gap.
6. **Close the gaps and run again.** Write the missing tests (in the main conversation, never by the reviewer), run them, then run this skill again. Repeat until PASS. For every new test, confirm that it fails against the mutation that exposed the gap and passes against the real code.

## Rules

- The reviewer mutates only a copy. The real working tree must not change during this skill; check `git status --short` before and after.
- Do not commit or push as part of this skill.
- Do not argue a GAP away without evidence. If you believe a survivor is equivalent, say why in one sentence, with `path:line`, and tell the user.
- PIT is an extra step, not a requirement: it is available only in modules with a `mutation` profile (today `dropfile-daemon`). A change in another module is reviewed with hand-made mutations only.
- Every `mvn` command the reviewer runs goes through a Linux Docker container (see `.claude/agents/test-gap-reviewer.md`, "Running tests: always inside a Linux container"), not the host OS. A test that skips itself depending on the platform (a Windows-only or Linux/macOS-only `assumeTrue`) would otherwise silently skip on a Windows host, and its mutations would misleadingly show as NO_COVERAGE or an untested scenario gap instead of actually running.

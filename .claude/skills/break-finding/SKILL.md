# break-finding

Answers "does this actually happen?" by trying to trigger a security or resource finding against a real build of DropFile, instead of reasoning about it from code. Use it to confirm a finding from `AUDIT.md` before trusting its status, to test a new, not-yet-written-down attack idea, to check that a fix really closes the attack it names, or — with no target named — to run the agent's standing catalog of generic attacks against the tunnel/handshake protocol and an OOM sweep against every endpoint. That catalog lives in `.claude/agents/finding-breaker.md` itself, not here, so it stays one list to keep current.

## Steps

1. **Find the target.**
   - A finding number from `AUDIT.md` (for example `8.1`), a free-text attack idea the user describes, or nothing — the user asking to "attack the tunnel", "try to break it", "run the full sweep" or similar, with no specific finding, means run the agent's default catalog with no narrowing.
   - If a number is given, read that entry's Where/Problem/Scenario/Access needed in the current `AUDIT.md` so the agent gets it verbatim, not a paraphrase.
2. **Pick the base commit.** `--base <commit>` if given (check it with `git rev-parse --verify <commit>^{commit}`); otherwise `HEAD`, so a fix just written in the working tree is what gets tested, not the committed state.
3. **Prepare the scratch directory.** A new, empty directory under the session scratchpad (an absolute path outside the repository), for example `<scratchpad>/break-<finding-or-"sweep">-<short hash>`. Do not create it yourself; the agent builds the copy and any Docker context into it.
4. **Run the reviewer** with the Agent tool, `subagent_type: "finding-breaker"`. Prompt: the finding's text (or the free-text scenario, or nothing beyond "run the default catalog" when no target was named), the base commit, and the scratch directory path. Do not tell the agent what the result should be, do not add your own opinion about whether the finding is real, and do not hand it your own list of attacks to try — the agent owns that list, because the user relies on the agent (not on the user's own security knowledge) to know what to attempt.
   If the agent cannot be found, stop and tell the user that `.claude/agents/finding-breaker.md` is missing.
5. **Check the report before you use it.**
   - `Real tree unchanged` must be `yes`. If it is not, stop, show the difference to the user, and do not continue.
   - Every claimed status (Reproduced / Partly reproduced / Not reproduced / Confirmed by code only / Skipped) must have an Evidence line next to it. A status with no evidence is not usable — ask the agent to re-run with evidence, or say so to the user.
   - For a catalog run, check that every category in the agent's own list (crypto/envelope tampering, protocol/command confusion, the OOM sweep across every endpoint, multicast, quickshare) has at least one row — a thin table that skips whole categories without saying why is not a complete sweep.
6. **Update `AUDIT.md` yourself**, in the main conversation — never let the agent edit it. For an existing finding, update its Status line with the new evidence (and tick the tracker only if the finding's fix was being tested and the attack failed). For a new attack idea that reproduced — whether named by the user or surfaced by the catalog's "Anything worth a closer look" section — add it as a new finding in the existing format (Where/Problem/Scenario/Access needed/Attacker gains/CWE/Status/Fix direction) before it is lost. A catalog row that reproduced something is exactly as real as a named finding; do not let it sit only in the agent's report.
7. **For a fix check:** run this skill twice on the same scenario — once against the commit before the fix (`--base <pre-fix commit>`) and once against the current working tree (default base, `HEAD`) — and compare. The attack succeeding on the first run and failing on the second, with the same scenario and evidence shape, is what "fixed" should mean; a `Not reproduced` on an unfixed base is a sign the harness tested the wrong thing, not that the finding was wrong.
8. **Re-run the full catalog periodically**, not just when a named finding is on the table — after a protocol change (handshake, tunnel, a new command handler) is the natural trigger, since that is exactly what the catalog targets first.

## Rules

- The agent builds and runs things, but only inside its scratch directory, by default inside a Docker container it builds there; the real working tree is read-only to it, exactly like `test-gap-reviewer`'s sandbox rule in `verify-tests`.
- Do not commit or push as part of this skill.
- Do not argue a `Not reproduced` result away without evidence of your own. If you believe the harness tested the wrong scenario, say why in one sentence and either fix the prompt and re-run, or tell the user.
- A finding that needs a hostile local user, a shared-write directory, or OS-level separation needs the two-user Docker harness, not the single-daemon one — don't accept a single-account "reproduction" of a multi-user claim.
- The attack catalog itself (what to try) belongs in `.claude/agents/finding-breaker.md`, so update it there, not here, when a new attack class should become standard — for example after a new endpoint, command or message type is added to the protocol.
- This complements `verify-tests` (are the tests good enough to catch a wrong fix) and `verify-spec` (does the implementation match a spec): `break-finding` is about whether an attack actually works against a running build, before or after the fix.

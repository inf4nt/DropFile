# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build & test

Requires **Java 25**. Each module uses Spring Boot 4.1 (`spring-boot-starter-parent`) as its parent; the root `pom.xml` is only an aggregator. There is no Maven wrapper, so use `mvn`.

```sh
mvn clean verify                      # what CI runs (.github/workflows/ci-cd.yml)
mvn package                           # builds the daemon, CLI and TUI jars used by development/ scripts
mvn -pl dropfile-daemon -am test -Dtest=ClassName -Dsurefire.failIfNoSpecifiedTests=false        # single test class
mvn -pl dropfile-daemon -am test -Dtest='ClassName#method' -Dsurefire.failIfNoSpecifiedTests=false # single method
# mutation testing of one class, run by hand (the `mutation` profile of dropfile-daemon; the report is in dropfile-daemon/target/pit-reports)
mvn -P mutation -pl dropfile-daemon -am test-compile dependency:properties org.pitest:pitest-maven:1.31.0:mutationCoverage -DtargetClasses='com.evolution.dropfiledaemon.pkg.ClassName*' -DtargetTests='com.evolution.dropfiledaemon.pkg.ClassNameTest'
```

The `verify-tests` skill (agent `test-gap-reviewer`) uses this and hand-made mutations to check that the tests of a change notice wrong code. It works in a copy of the repository, never in the working tree.

The `break-finding` skill checks a finding from `AUDIT.md`, or a new attack idea, against a real build in three separate agent runs: `finding-confirmer` reads the code and fixes the success criterion, `finding-breaker` attacks (a local daemon, a capped or two-user Docker container, or a harness against a bundled library) and leaves a reproduction script, and `finding-confirmer` re-runs that script without seeing the attack report. Both work in copies, never in the working tree, and give evidence, never a severity judgment.

The `run-audit` skill (agent `security-auditor`) looks for new findings by reading the code, and `verify-audit` (agent `audit-fact-checker`) checks that the files, classes, endpoints, properties and commits cited in `AUDIT.md` exist.

Inter-module dependencies resolve through `${project.version}`, so build from the root (or use `-am`) after changing `dropfile-common`, `dropfile-store` or `dropfile-client`. When you bump the version, update every module `pom.xml` as well as the root one.

## Running locally

`development/README.md` has the details. After `mvn package`:

- `development/dev-daemon.{sh,cmd}`, `development/dev-cli.{sh,cmd}` and `development/dev-tui.{sh,cmd}` start a daemon, CLI or TUI instance. The instance defaults to `dev2` on port `18182`; override it with `DROPFILE_DEV_INSTANCE` / `DROPFILE_DEV_PORT` (and `DROPFILE_DEV_HOST` for the CLI; the daemon rejects any non-loopback host with a 404, so use it only to test that restriction). Instance data lives in `conf/<instance>/`. The scripts fail if `target/` holds more than one jar.
- A daemon launched from the IDE uses port `18181` and the root `conf/` directory, so it stays separate from the script instances.
- To test daemon-to-daemon flows, start two instances with different names and ports.

Docker (`docker/`) and release packaging (`release/release.<target>.sh`, plus `release.windows.x64.bat`; each builds inside Docker and writes `release/dropfile-<target>.tar.gz`: linux/macos/windows x64 bundles with a Temurin JRE, plus a portable one without a JRE whose `installer/` holds the Termux and Linux install scripts) are separate from day-to-day development. CI runs tests on PRs to `main`/`master`; a push builds all release targets and updates the `nightly` GitHub release.

The image in `docker/` (`docker/Dockerfile`, started by `docker/build.run.sh` with one of the two compose files) runs the daemon and the CLI in one container named `dropfile`, on port 28282. The daemon is the main process, and the CLI runs through `docker exec` (see `docker/dropfile-cli.docker.wrapper.sh`), so it reaches the daemon over loopback. `dropft` runs the same way (`docker/dropfile-tui.docker.wrapper.sh`).

## Architecture

Three Spring Boot applications share libraries:

- **dropfile-common**: crypto primitives, DTOs and stream utilities in `io/` (most of the common tests live there).
- **dropfile-store**: the persistence framework. `KeyValueStore` / `SingleValueStore` / `BootstrapStore` have runtime, file-backed and cacheable variants, serialized as JSON. Which variant each store uses is wired in `DropFileDaemonConfiguration`:
  - Encrypted files (`CryptoFileOperations`, ChaCha20-Poly1305): `.daemon.bin` (token), `.node.identity.bin` (node RSA keys), `.trustin.bin`, `.trustout.bin`.
  - Plain JSON files: `share.entries.json`, `download.entries.json`, and `.installation.json`, the seed the file-encryption key is derived from. Because the seed sits next to the encrypted files, that encryption is obfuscation, not protection against local read access. The daemon does not restrict the permissions of `conf/` and its files either (the process umask on POSIX, the inherited ACL on Windows), and a copied folder is a working installation. This is accepted by design (CWE-276): simplicity ("copy the folder and run") and a threat model that excludes an attacker with access to the operating system as the same user or as root. Do not report it and do not add `chmod`, ACL or secret-store code. The reasoning and the possible fix (the seed in the secret store of the OS) are in `README.md`, "Accepted by design".

  **File stores rewrite the whole file on every change, and a cacheable store reads it again after a change. This is accepted by design: do not report it and do not propose an append-only log, sharding, one file per entry, deferred writes, a write-through cache or an embedded database.** The stores hold hundreds or thousands of entries, and a write costs about the same (10 to 60 ms on Windows) whatever the size, because creating the file and the atomic move dominate. Downloads write to the store only when their status changes, not per chunk. The plain JSON files stay readable and editable by hand, with the daemon stopped (see `README.md`, "What is in `conf/`"); a running daemon does not notice an edit and overwrites it on its next change, and detecting that is not planned.
  - In memory only (lost on restart): access keys, quickshare links, handshake sessions.
  
  The CLI and the TUI use only the secret and seed stores, to read the daemon token.
- **dropfile-client**: the client of the daemon's control plane, used by the CLI and the TUI, without Spring: `DaemonClient`, the wiring of the token store (`DaemonSecretStoreFactory`, which reads the seed from its file each time, because the TUI runs long enough for the daemon to create it), the daemon state check (`DaemonProbe`) and the daemon start (`DaemonStarter`).
- **dropfile-daemon**: a long-running HTTP server (virtual threads, port 18181).
- **dropfile-tui**: the terminal UI (`dropft`), Spring Boot + TamboUI (Toolkit DSL), specified in `specs/tui/`, in every release archive. Only the main class and the packages `config` and `terminal` know Spring. Screens change only on the UI thread; background results arrive as `UiTask` events. Tests drive the screens without a terminal through `app/TestUi`; they do not use Mockito.
- **dropfile-cli**: a picocli + Spring Boot client (`dropf`). All daemon calls go through `DaemonClient` of `dropfile-client`. Commands live under `command/`, grouped as `connections`, `daemon` and `quickshare`; `RootCommand` also exposes `start`/`status`/`shutdown` shortcuts. Global options (`--live`, `--list`, `--table`, `--stacktrace`, `--ignore-error`, `-y` for auto confirmation) are added to every command at runtime in `DropFileCliCommandLineRunner`. The terminal UI is `dropfile-tui`.

### Daemon HTTP surface: two planes

- **Control plane, `/api/*`** (`controller/api`): used only by the CLI. Requests need a Bearer token. The daemon regenerates the token on every start and writes it encrypted to `conf/.daemon.bin`, and the CLI reads it from the same secrets directory. That is why the CLI and daemon must share `dropfile.daemon.daemon-secrets.directory`. Invalid tokens, and requests from non-loopback addresses, get a **404**, not a 401 or 403.
- **Peer plane** (`controller/server`): handshake (`/s/h`), session renewal (`/s/h/s`), readiness (`/s/h/r`), the encrypted tunnel (`POST /s/t`) and quickshare downloads (`GET /s/qs/{id}`). Path constants live on the controllers (`ServerHandshakeRestController`, `ServerTunnelRestController`, `ServerQuickShareRestController`).

Both planes share one port, and `server.address` is not set, so the daemon listens on all interfaces; the peer plane needs that. `GlobalOncePerRequestFilter` therefore accepts `/api/*` only from a loopback source address (`getRemoteAddr()`, checked before the token) and answers anything else with a 404. The check is hardcoded; there is no setting. A Cloudflare Tunnel that forwards the whole port reaches the daemon from loopback, so `/api/*` stays reachable through it and only the token protects it.

Request handling is built from custom filters wired in `security/SecurityConfig`, not from Spring Security authorization rules. In order: `GlobalRateLimitingFilter`, then `WatchdogRequestBodyLimiterFilter`, then `GlobalOncePerRequestFilter` (loopback check and token check for `/api/*`, plus activity/traffic tracking, which drives idle shutdown). Their servlet auto-registration is disabled on purpose. When you add an endpoint prefix, decide whether it belongs in these filters' path checks.

**The rate limiter is a fuse, not DoS protection (accepted by design: do not report it, do not "fix" it with per-IP limits).** `GlobalRateLimitingFilter` uses global semaphores so that one CPU is not overloaded by honest bursts. Every request takes a permit, including invalid and unauthenticated ones, and a stalled request holds it until the async request ends. Anyone who can reach the port can therefore starve the handshake, tunnel or quickshare permits; the same goes for a UDP flood on the multicast port and for a trusted peer that fills the replay-protection map. The project is not meant to resist deliberate overload; a deployment that needs that puts a proxy, firewall or Cloudflare with rate-limiting rules in front of the port. Per-IP limits do not work behind a Cloudflare Tunnel (all requests come from loopback), and a human-verification challenge does not suit daemon clients. The reasoning is in `README.md`, "Security model and limitations", and `specs/rate-limiter-is-a-fuse.md`.

### Startup phases

`bootstrap/ApplicationPhaseBootstrapRunner` runs every `ApplicationInitializationPhase` bean (in `bootstrap/phase`, ordered with `@Order`) on `ApplicationReadyEvent`, then publishes `DropFileDaemonApplicationReadyEvent`. Until that event fires, `EndpointReadinessGuardAspect` answers **every** controller request with 404. A duplicate `@Order` value on a phase aborts startup (`ApplicationInitializationPhaseOrderValidatorBeanFactoryPostProcessor`). Code that needs the stores or directories ready should listen for the DropFile ready events, not for Spring's.

### Handshake and tunnel

**Trust model (do not weaken, do not "fix"):** the access key is the only authenticator of the first connection, and it **must travel over a secure out-of-band channel** (in person, a trusted messenger). The protocol assumes that channel is secure; if it is not, the protocol does not work. Anyone who holds the key can pair, and a party that holds the key and sits on the network path can impersonate the other side. This is a trust assumption, not a bug, and no change to the handshake can compensate for it. Do not report a leaked or intercepted access key as a vulnerability, and do not add handshake fields to defend against it. The access key is single-use with a 10-minute TTL, and that is the whole mitigation.

**Accepted by design: do not report these as findings, and do not add protocol fields to "fix" them.** The reasoning is in `README.md`, "Security model and limitations".

- **A leaked or intercepted access key**, including an attacker who holds it and sits on the network path. See above.
- **A malicious peer relays another node's handshake response.** The protocol cannot tell a node that answers itself from one that forwards, and it does not need to: the relay learns no tunnel keys and cannot read or change the traffic.
- **Addresses in multicast announcements.** The addresses are inside the signed payload, so only a trusted peer can announce them, and an address is only a hint: the daemon uses it after a signed readiness check. A trusted peer can make the daemon send a readiness POST to any address on the LAN, with a fixed path and body and without seeing the result. This is not a vulnerability.

- **Handshake** (`handshake/`, server side in `HandshakeFacade`): the first connection uses an out-of-band access key (`xxxx-xxxx-xxxx`, single use, 10-minute TTL; its id is the SHA-256 of the key). It exchanges RSA-2048 identity keys (one pair per peer pair, persisted in `conf/.trustin.bin` / `.trustout.bin`) and ephemeral X25519 keys. Each node also has one persistent RSA identity in `conf/.node.identity.bin` (`NodeIdentityStore`), used for the node fingerprint, the node keys in the handshake response and multicast discovery signatures. Tunnel keys are derived with HKDF-SHA256 from the X25519 secret, salted with both sides' salts, one key per direction, and stay in memory only. Later reconnects use mutual RSA signatures and need no secret. Every signature and derived key uses a label from `CryptoDomainSeparationConstants`; give new ones their own label. `ReplyAttackGuard` covers the handshake, session, readiness and tunnel requests (`dropfile.daemon.security.replay.*`).
- **Tunnel** (`tunnel/`): every peer operation is a *command* sent through `POST /s/t`. The client side is `TunnelClient`. On the server side, `DefaultTunnelDispatcher` checks the session TTL and keys, decrypts the payload (ChaCha20-Poly1305, with the fingerprint as AAD), runs replay protection, then dispatches by command name. The response is streamed back compressed (gzip, optional) → encrypted → traffic-monitored, prefixed with the request id.
- **To add a peer operation**, implement `CommandHandler<T, R>` (or `VoidCommandHandler`) as a `@Component` with a unique `getCommandName()`; examples are in `tunnel/command`. A handler may return an `InputStream`, `byte[]`, `String`, or an object (serialized to JSON).

Downloads (`download/`) are orchestrated as manifest-plus-chunk streams over the tunnel and controlled by the `dropfile.daemon.download.*` / `tunnel.*` properties. Quickshare serves files and folders without a handshake. Every link has a fixed 10-minute TTL (`ApiQuickShareFacade`). Single-use links expire when a download *starts*, so anything that opens the link first (a messenger preview, a scanner, a `HEAD` request) uses it up; this cannot be fixed reliably, so it is accepted and documented in the README, and is not a finding. Secure mode streams an AES-256 zip (zip4j) wrapping an inner zip, built on the fly in `StreamingArchiveService` with no temp files. LAN peer discovery uses multicast (`multicast/`, `discovery/`).

### Configuration

Daemon defaults are in `dropfile-daemon/src/main/resources/application.properties`. All paths derive from `dropfile.daemon.application-home.directory` (default `${user.dir}`).

Installed builds are configured through `conf/dropfile-daemon.application.properties` (for example `dropfile.daemon.external-host` for Cloudflare-tunnel setups). The launchers pass `-Dspring.config.location=file:...`, which **replaces** the classpath file instead of overriding it; the release build copies `application.properties` into `conf/` for that reason. Properties are injected with `@Value("${...}")` and no defaults, so a new key must go into `application.properties`, and an existing installation whose `conf/` file lacks the key will fail to start. That is accepted (see "No backward compatibility").

The launchers (`release/unix`, `release/windows`, `release/portable/bin`) set the JVM limits from `DROPFILE_DAEMON_CPU_COUNT` / `DROPFILE_DAEMON_RAM_MB_XMX` (default 1 CPU, 256 MB heap) and the `DROPFILE_CLI_*` and `DROPFILE_TUI_*` equivalents. The launchers of `dropft` switch Spring AOT on and make no start-up cache; its settings file is `conf/dropfile-tui.application.properties`, for which the rules above hold. The daemon shuts itself down after `dropfile.daemon.idle.shutdown-timeout` (30m) without activity.

## Machines shared with other users

DropFile should be usable on a machine where other users have accounts, as far as that is possible, so a hostile local user is in scope where a reasonable fix exists: do not judge
a finding as harmless because "there is only one user". Secrets must not be required on the command line (audit 5.3). The protection of `conf/` is obfuscation rather than security
(see "Architecture"): the user is expected to close the DropFile folder with the means of the operating system, and `README.md`, "Machines shared with other users", says so.
This does not reopen the decisions above: the daemon still sets no file permissions itself. Root and processes of the same user are out of scope.

## Language

Everything in the repository is written in English: specs in `specs/`, README and other docs, code comments, test comments and log messages. The maintainer may discuss tasks in another language; translate anything that goes into a file.

## Code style

Do not add `static` to methods or members unless it is needed. A helper inside a class is a `private` instance method by default. Use `static` for constants, real stateless utility classes and factories, or when something outside an instance has to call the method.

## No backward compatibility

The project does not maintain backward compatibility. Do not design for mixed versions: no compatibility between different daemon versions, no protocol or DTO versioning for old peers, no migration of stored data (`conf/`, store files), no defaults added just so old installations keep starting, and no deprecation periods. Change formats, protocols, properties and APIs directly. Do not raise compatibility as a question or a risk when planning or reviewing a change.

This is a deliberate choice, not a missing feature: the `ApplicationInitializationPhase` mechanism could host data migrations and versioning, but the maintainer does not want to maintain migrations for this personal project. Do not propose adding them.

## Testing notes

Daemon tests run with Mockito as a `-javaagent` (configured in the module's surefire plugin through `maven-dependency-plugin:properties`). Run tests through Maven, or replicate that argLine in your IDE.

When you test the CLI by hand or in scripts, pass `--list` to commands that print data (for example `dropf quickshare ls --list`) to get a list of JSON objects. The default table wraps long values such as quickshare ids across several lines, so searching it for a full id fails. `--table` is the table form; every data-printing command has both options.

Test coverage is thin (about 25 test classes, only in `dropfile-common` and `dropfile-daemon`). The handshake, `DefaultTunnelDispatcher` and `ReplyAttackGuard` need negative-case tests most: tampered payloads, replays, expired sessions.

## Documentation

`README.md` describes user-facing behavior: commands, endpoints, defaults, TTLs, file layout and the security model. When you change any of these, update the README in the same change; it went stale before. Keep its security claims modest: the protocol has not been audited.

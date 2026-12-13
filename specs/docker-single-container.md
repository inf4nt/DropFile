# Spec: daemon and CLI in one Docker container

Status: implemented and verified for both compose files (see "Run results" in section 6). Not verified: `dropfile-cli.docker.wrapper.sh` (needs a TTY) and access from another machine (T7).
Order of work: **this spec first, then** [api-control-plane-exposure.md](api-control-plane-exposure.md).

## 1. Context and problem

Before this change, [docker/](../docker/) had two images and two containers:

- `Dockerfile.daemon` built only the daemon, `Dockerfile.cli` built only the CLI.
- `dropfile-daemon` listened on port `28282` (`SERVER_PORT`); `dropfile-cli` was kept alive with
  `java -jar /app/app.jar && tail -f /dev/null`.
- The shared volume `dropfile-daemon-share` (`/daemon-conf`) was needed so the CLI could read the token and the seed.
- Commands ran through [dropfile-cli.docker.wrapper.sh](../docker/dropfile-cli.docker.wrapper.sh):
  `docker exec -it dropfile-cli java -jar app.jar "$@"`.
- The CLI reached the daemon by the name `dropfile-daemon` (`DROPFILE_DAEMON_HOST`), so the daemon saw the CLI coming from another container's address, not from loopback.

That blocked restricting `/api/*` to localhost (see [api-control-plane-exposure.md](api-control-plane-exposure.md)): the daemon saw the CLI at the address of another container,
which is assigned dynamically and is not loopback.

## 2. Decision

The daemon and the CLI run in **one container**. The daemon is the container's main process, and the CLI is invoked through `docker exec`.
The CLI reaches the daemon at `127.0.0.1` inside the container, and no shared volume for secrets is needed: both use the same file system.

## 3. Requirements

| # | Requirement |
|---|---|
| D1 | One `Dockerfile` builds one image that contains both jars: the daemon and the CLI. |
| D2 | The container's main process is the daemon. When the daemon stops (including `dropf shutdown`), the container exits. |
| D3 | The CLI runs with `docker exec` in the same container and connects to the daemon at `127.0.0.1` on the daemon port (`28282`). |
| D4 | The CLI reads the token and the seed from the same `/daemon-conf` directory the daemon writes to. No separate shared volume for the CLI. |
| D5 | One service in `docker-compose.yaml` and one in `docker-compose.no-mount.yaml`. No separate CLI container, no `dropfile-network`, no volume shared between services. |
| D6 | Port `28282` is still published to the host for peers. Mounting the share directory (`$SHARE_DIRECTORY`) works in the mount variant as before. |
| D7 | The files in `/daemon-conf` (`.daemon.bin`, `.node.identity.bin` and `.installation.json`) survive restarts through a named volume, as before. The trust and share stores (`.trustin.bin`, `.trustout.bin`, `share.entries.json`, `download.entries.json`) live in `/app/conf` and survive `docker restart`, but not `down` or a rebuild. |
| D8 | The wrapper script runs the CLI in this container: `docker exec -it dropfile java -jar cli.jar "$@"`. |
| D9 | `docker/build.run.sh` and `docker/down.sh` keep working with no change in behavior for the user. |

Out of scope: changes to the release archives (`release/`), running the CLI outside the container, orchestrators other than Docker Compose, several daemons in one container.

## 4. Design

- **One `docker/Dockerfile`** instead of two: a shared build stage (`common`, `store`, then `daemon` and `cli` through `mvn package`),
  and a final image `bellsoft/liberica-openjre-alpine:25` with two files, `daemon.jar` and `cli.jar`, in `/app`.
  `ENTRYPOINT ["java", "-jar", "daemon.jar"]`. `Dockerfile.daemon` and `Dockerfile.cli` are removed.
- **Service environment variables** (shared by both processes; `docker exec` inherits them from the container):
  - `SERVER_PORT=28282` (daemon);
  - `DROPFILE_DAEMON_PORT=28282` (CLI; the daemon does not read this property, only the CLI does);
  - `DROPFILE_DAEMON_DAEMON-SECRETS_DIRECTORY=/daemon-conf`, `DROPFILE_DAEMON_INSTALLATION-SEED_DIRECTORY=/daemon-conf` (shared);
  - `DROPFILE_DAEMON_EXTERNAL-HOST: host.docker.internal:28282`, only in the mount variant, as before;
  - `DROPFILE_DAEMON_HOST` is not set: the CLI defaults to `127.0.0.1`.
- **Container and service name:** `dropfile` (instead of `dropfile-daemon` and `dropfile-cli`). Decided.
- **Compose:** one service, the `dropfile-daemon-share` volume only for `/daemon-conf`, `ports: 28282:28282`, and in the mount variant a read-only bind mount of `$SHARE_DIRECTORY`.
- **CLI wrapper:** `dropfile-cli.docker.wrapper.sh` runs `docker exec -it dropfile java -jar cli.jar "$@"`.
- **`dropf start` inside the container** is not needed: the daemon starts with the container. `dropf status` and the other commands work as before.

## 5. Tasks

1. Create the single `docker/Dockerfile` and check that the image builds; remove `Dockerfile.daemon` and `Dockerfile.cli`.
2. Rewrite `docker/docker-compose.yaml` and `docker/docker-compose.no-mount.yaml` with one service.
3. Update `docker/dropfile-cli.docker.wrapper.sh` (container name, jar name).
4. Check `docker/build.run.sh` and `docker/down.sh`: they must refer to names that still exist.
5. README, section "Running the daemon in Docker": **updated** (one container, CLI through the wrapper).
6. `CLAUDE.md`, section "Running locally": **updated** (a paragraph about the single `dropfile` container after the paragraph about Docker and releases).
7. Manual testing (section 6).

## 6. Acceptance criteria and manual testing

- `docker compose build` and `up -d` succeed for both compose files.
- Acceptance criteria A1–A6 below pass for **each** of the two variants: with a shared file system (`docker-compose.yaml`) and without one (`docker-compose.no-mount.yaml`).
- The README matches the actual behavior.

### Acceptance criteria (both compose files)

CLI commands below run through the wrapper or `docker exec -it dropfile java -jar cli.jar ...`.
Downloads are checked **from the host** through the published port: `http://127.0.0.1:28282/s/qs/<id>`.
The links printed by `quickshare add` with the container's interface addresses (`wireless`/`ethernet`) are not reachable from the host, and the `external` link is built
only when `external-host` is set, so the check uses the relative path `/s/qs/<id>` with the host address and port filled in.

| # | Variant | Action | Expected |
|---|---|---|---|
| A1 | both | `status` | The CLI gets the daemon status, exit code 0 |
| A2 | shared FS | Put a file at `~/dropfile-daemon-share-mount/test.txt`, run `quickshare add <path inside the container>/test.txt --secure false --single-use false` | The command succeeds and prints the link id |
| A3 | no shared FS | Create a file inside the container (`docker exec dropfile sh -c 'echo hello > /tmp/test.txt'`), run `quickshare add /tmp/test.txt --secure false --single-use false` | The command succeeds and prints the link id |
| A4 | both | `quickshare ls` | The added file is listed with the same id |
| A5 | both | `curl -o out.txt http://127.0.0.1:28282/s/qs/<id>` from the host | `200`, and `out.txt` matches the source file |
| A6 | no shared FS | `quickshare add <file path on the host> --secure false --single-use false` (the file does not exist inside the container) | The command fails: the host file system is not available to the container |

The goal of the acceptance run is to check the dockerization (build, start, network, file system, port), not the application logic.
That is why `--secure false` (the file itself is downloaded, not an encrypted archive) and `--single-use false` (the link can be opened again) are used.
In the shared-FS variant, the file path inside the container is the same as `$SHARE_DIRECTORY` on the host (the bind mount uses the same path).

Additional checks (besides A1–A6):

| # | Action | Expected |
|---|---|---|
| T1 | `docker/build.run.sh`, answer `n` (no mount); then answer `y` (mount) | Both times one `dropfile` container runs, and `docker ps` shows one service |
| T2 | `docker exec -it dropfile java -jar cli.jar status`: the CLI receives the container's environment variables (port `28282`, directory `/daemon-conf`) | The command succeeds (the CLI got the container variables, see section 7) |
| T3 | Wrapper `dropfile-cli.docker.wrapper.sh status` | Same as T2 |
| T4 | Note the checksum of `/daemon-conf/.installation.json` (`docker exec dropfile md5sum ...`), run `docker restart dropfile`, compare the checksum and run `status` | The checksum is unchanged and `status` succeeds: the `/daemon-conf` volume survived and the CLI reads the new token (D7). Quickshare links are kept only in memory and are gone after a restart |
| T5 | `dropf shutdown` through the wrapper | The daemon stops and the container exits (D2) |
| T6 | `docker/down.sh` | The container is removed with no errors |
| T7 | From another machine on the LAN, open `http://<host IP>:28282/s/h/r` | The server answers (not "connection refused"): the port is published (D6) |

Quickshare links live for 10 minutes, so steps A2–A5 must be done within that time.

Notes from the run:
- The `quickshare ls` table wraps a long `Id` over several lines. For checks use `quickshare ls --list` (a list of JSON objects); `--table` gives the table. Every command that prints data has these options.
- A download with `--secure false` is served with `Content-Encoding: gzip`, so A5 needs `curl --compressed`.
- The shared-FS variant on a Windows host was started from Git Bash with `MSYS2_ENV_CONV_EXCL=SHARE_DIRECTORY` and `MSYS_NO_PATHCONV=1`: without them Git Bash turns the path into `C:/...` and Docker rejects the mount.

### Run results (Docker 29.10.1, Windows 11)

| Check | No shared FS | Shared FS |
|---|---|---|
| Image build | succeeded | same image |
| A1 `status` | succeeded (exit code 0) | succeeded |
| A2 / A3 `quickshare add` | succeeded (A3) | succeeded (A2) |
| A4 `quickshare ls` | entry present | entry present |
| A5 download from the host | `200`, `hello-docker` | `200`, `hello-mount` |
| A6 host file unavailable | error (exit code 1) | unreachable path: error (exit code 1) |
| `/api/*` from the host through port `28282` | `404` | `404` |
| T4 restart | not run | `.installation.json` checksum unchanged, `status` succeeded |
| T5 `shutdown` | not run | the container exited (code 0) |
| T6 `down.sh` | not run | container and network removed |

Not verified: the wrapper `dropfile-cli.docker.wrapper.sh` (it uses `-it`, and there is no TTY in the test environment), T7 (another machine on the LAN), and `build.run.sh` as a whole (it asks for interactive input).

## 7. Open questions

None.

Decided and verified:
- The container and service name is `dropfile`; the `-it` flag stays in the wrapper as it is.
- The file is `docker/Dockerfile`: nothing in `.github/` mentions Docker, and `release/` uses its own `Dockerfile.release.*`, so the rename breaks nothing.
- `docker exec` passes the container's environment variables to the process, including names with a hyphen (`DROPFILE_DAEMON_DAEMON-SECRETS_DIRECTORY`):
  checked on `alpine:latest` (Docker 29.10.1) and confirmed on the real image by running the CLI inside the container (A1).

# Spec: `/api/*` accepts requests from localhost only

Status: implemented. Automated tests and manual checks M1–M4, M6 and M7 passed (section 6, "Run results"). Only M5 on a live daemon was not verified.
Order of work: **first** [docker-single-container.md](docker-single-container.md), then this spec.

## 1. Context and problem

The daemon serves two planes on one port (`18181`):

- **Control plane `/api/*`** is used only by the CLI (`dropf`).
- **Peer plane `/s/*`** is used by other daemons and by quickshare receivers.

`server.address` is not set ([application.properties](../dropfile-daemon/src/main/resources/application.properties), `server.port=18181`),
so the daemon listens on all interfaces. The peer plane needs that, but it also made `/api/*` reachable from the network.
Before this change, the only protection for `/api/*` was the Bearer token, checked by
[GlobalOncePerRequestFilter](../dropfile-daemon/src/main/java/com/evolution/dropfiledaemon/security/GlobalOncePerRequestFilter.java).
The client address was not checked anywhere.

### Decisions (and why)

- **CLI ↔ daemon over REST, not over a socket** (like Docker). REST is simpler to write and to test. This is a deliberate choice.
- **The CLI and the daemon run on the same machine** (in Docker, in the same container). There is no use case for running the CLI from another network, so `/api/*` is only needed from localhost.
- **Hardcoded, not configurable.** There is no reason to allow other addresses right now, so there is no new property in `application.properties`.
  If a remote CLI is needed later, a setting can be added then (the project has no backward compatibility).
- **The token does not change.**
- **The check uses the TCP connection address (`request.getRemoteAddr()`), not the `Host` header.** The client sets the header itself; the connection address cannot be forged.
- **Refusal answers `404`**, like an invalid token does. `403` would reveal that `/api` exists.
- **Cloudflare Tunnel: no check of `X-Forwarded-For` / `CF-Connecting-IP` headers in the code.**
  Known limitation: with `cloudflared tunnel --url http://localhost:18181` requests reach the daemon from loopback,
  so `/api/*` stays reachable through the tunnel and is protected only by the token.
  Restricting the tunnel to the `/s` path does not seem possible: the controllers define full paths (`/s/h`, `/s/t`), and if `cloudflared` prepends `/s` to the origin path the result is `/s/s/...`.
  How `cloudflared` treats a path in `--url` is **not verified**.
  This residual risk is accepted and is documented in the README (section "CLI-to-Daemon Control Plane") and in `CLAUDE.md`.

## 2. Requirements

Numbering is used for references from tasks and tests.

| # | Requirement |
|---|---|
| R1 | A request to a path under `/api/*` whose source address is not loopback gets `404` with an empty body. |
| R2 | The address check runs **before** the token check. |
| R3 | A request rejected by address does **not** call `activityTracker.markApiRequest` and does not extend the daemon's idle timer. |
| R4 | A request from a loopback address with a valid token works as before. |
| R5 | A request from a loopback address with an invalid token gets `404`, as before. |
| R6 | Paths under `/s/*` are not affected by the address check. |
| R7 | Loopback is decided like this: if `request.getRemoteAddr()` is empty (`null` or blank), the address is not loopback; otherwise `InetAddress.getByName(remoteAddr).isLoopbackAddress()`. If the address cannot be parsed, it is not loopback either (answer `404`). The explicit emptiness check is needed because `getByName("")` and `getByName(null)` return the loopback address. The Tomcat container reports an IP literal, so no DNS lookup happens. |
| R8 | A rejection by address is logged at `debug` level, without the token and without the request body. |

Out of scope: a configurable address list, subnets (CIDR), checking forwarded headers, a separate loopback port, changing the token.

### Scenarios

- Given source `127.0.0.1` and a valid token. When `GET /api/...`. Then `200`.
- Given source `::1` and a valid token. Then `200`.
- Given source `::ffff:127.0.0.1` and a valid token. Then `200`.
- Given source `192.168.1.20` and a valid token. When `GET /api/...`. Then `404`, and the idle timer is unchanged.
- Given source `127.0.0.1` and no token. Then `404`.
- Given source `192.168.1.20`. When `POST /s/t`. Then the behavior is as before.
- Given header `Host: 127.0.0.1` and source `192.168.1.20`. Then `404`.
- Given a source address that is empty, `null` or not parseable as an IP. Then `404`.

## 3. Design

- Change only [GlobalOncePerRequestFilter](../dropfile-daemon/src/main/java/com/evolution/dropfiledaemon/security/GlobalOncePerRequestFilter.java):
  in the `path.startsWith("/api")` branch, first check that the source address is loopback (a private method of the filter), and only then check the token.
  The filter order in `SecurityConfig` does not change. There are no new classes or properties.
- **Docker:** done after [docker-single-container.md](docker-single-container.md). There the daemon and the CLI move into one container,
  and the CLI reaches the daemon at `127.0.0.1` inside the container, so nothing needs to be configured.
  Requests from the host through the published port do not come from a loopback address (verified on Docker Desktop, see M6) and get `404`.

## 4. Tasks

1. Add the loopback check to `GlobalOncePerRequestFilter` before the token check and before `markApiRequest` (R1–R7).
2. Add the debug log of a rejection (R8).
3. Filter tests (`MockHttpServletRequest` with the needed `remoteAddr`): R1, R2, R3, R4, R5, R6, R7, `Host` spoofing.
4. README: **updated** (section 5).
5. `CLAUDE.md`: **updated** (section 5).
6. `development/README.md`: **updated** (description of `DROPFILE_DEV_HOST`).

All three files were checked against the implemented behavior.

## 5. Documentation

What changed in the documentation:

- README, section "CLI-to-Daemon Control Plane": `/api/*` accepts requests only from localhost, the token stays mandatory, and the peer plane `/s/*` is still reachable from the network;
  the paragraph about a remote CLI is replaced by "No remote CLI"; a warning says that a tunnel or proxy on this machine arrives from localhost.
- README, section "Public Internet Routing (Cloudflare Tunnel)": unchanged.
- README wording about security stays modest: the protocol has not been audited.
- `development/README.md`: `DROPFILE_DEV_HOST` still changes the daemon address for the CLI, but the daemon accepts `/api/*` only from localhost,
  so any other address gives `404`; such a value is only for testing this restriction.
- `CLAUDE.md`: the bullet about the dev scripts (`DROPFILE_DEV_HOST`), the Control plane bullet (`404` for non-loopback addresses too),
  the paragraph "Both planes share one port…" (the check in `GlobalOncePerRequestFilter`, hardcoded, the Cloudflare Tunnel limitation)
  and the description of the filter chain (loopback check and token check for `/api/*`).

## 6. Acceptance criteria

- Requirements R1–R8 are covered by tests or explicitly checked by hand.
- `mvn clean verify` passes.
- Manual testing is done (see below).
- The README and `CLAUDE.md` match the actual behavior.

### Manual testing

Preparation: `mvn package`, start the daemon with `development/dev-daemon.{sh,cmd}` (port `18182`).
The token is stored encrypted in `conf/`, so requests with a token are made through `dev-cli`, which adds it itself.
To send a request from a non-loopback address, run `dev-cli` with `DROPFILE_DEV_HOST=<LAN-IP>` (this machine's LAN IP, for example `192.168.1.x`):
the daemon then sees `<LAN-IP>` as the source address instead of `127.0.0.1`.

| # | Action | Expected |
|---|---|---|
| M1 | `dev-cli status` (default `DROPFILE_DEV_HOST=127.0.0.1`) | Works as before |
| M2 | `DROPFILE_DEV_HOST=<LAN-IP> dev-cli status` | The command fails (the daemon answered `404`) |
| M3 | `curl -i http://127.0.0.1:18182/api/...` without a token | `404` |
| M4 | `curl -i http://<LAN-IP>:18182/s/h/r` (peer plane, no handshake) | `404`, like any invalid request |
| M5 | Repeat the requests from M2 in a loop for longer than the idle timeout (set a small `idle.shutdown-timeout`) | The daemon shuts down on idle; rejected requests do not extend the timer (R3) |
| M6 | Docker (one container, after `docker-single-container.md`): `docker exec -it dropfile java -jar cli.jar status`; then from the host `curl -i http://127.0.0.1:28282/api/...` through the published port | The CLI command works; the request from the host gets `404` (the Docker gateway address is not loopback) |
| M7 | Logs with `debug` enabled for M2 | The rejection is logged; the token and the request body are not in the log (R8) |

The request in M4 cannot tell "blocked by address" from "invalid request": both give `404`. That `/s/*` is not blocked by address (R6) is proven by an automated test.

Assumption: a request from the host through a Docker published port arrives from the gateway address, not from `127.0.0.1`.
Verified in M6 on Docker Desktop (Windows 11, Docker 29.10.1). Not tested on other hosts (Linux, macOS).

### Run results

Implementation: a private check in [GlobalOncePerRequestFilter](../dropfile-daemon/src/main/java/com/evolution/dropfiledaemon/security/GlobalOncePerRequestFilter.java)
(an emptiness check and `InetAddress.getByName(...).isLoopbackAddress()`), tests: [GlobalOncePerRequestFilterTest](../dropfile-daemon/src/test/java/com/evolution/dropfiledaemon/security/GlobalOncePerRequestFilterTest.java).

- `mvn clean verify`: succeeded, 245 tests in `dropfile-daemon` (25 of them new) and 154 in `dropfile-common`, no errors.
- The new tests cover R1–R7: loopback `127.0.0.1`, `127.0.0.2`, `::1`, `0:0:0:0:0:0:0:1` and `::ffff:127.0.0.1` pass; `192.168.1.20`, `10.0.0.1`, `172.17.0.1`, `8.8.8.8`, `2001:db8::1` and `fe80::1%eth0` get `404`
  without touching the token and without `markApiRequest`; the `Host: 127.0.0.1` header does not help; empty, blank, `null` and garbage addresses get `404`;
  `/s/t` is not affected. R8 (the debug log) is not covered by a test.
- Manual checks on a dev daemon (port `18182`, machine LAN address `192.168.1.8`):

| Check | Result |
|---|---|
| M1 `dev-cli status` | Works, exit code 0 |
| M2 `DROPFILE_DEV_HOST=192.168.1.8 dev-cli status` | Exit code 1, `handleUnsuccessful`: the daemon answered `404` to `GET /api/daemon/info` |
| M3 `curl` without a token to `127.0.0.1` and to the LAN address | `404` in both cases |
| M4 `curl http://192.168.1.8:18182/s/h/r` | `404` (the port is reachable from the network; the answer is the same as for any invalid request) |
| M6 Docker, host → published port with a real token | The image was rebuilt with the new filter; the token was copied from the container's `/daemon-conf`; `dev-cli status` from the host to `127.0.0.1:28283` exited with code 1, and the daemon log (`DEBUG`) has `Rejected API request from a non-loopback address: GET /api/daemon/info`; `status` inside the container works (exit code 0) and added no new rejections to the log |
| M7 debug log | The `Rejected API request ...` entry appeared with the method and path, without the token and body |

Conclusion: on this Docker Desktop, a request from the host through the published port does not arrive from a loopback address, so `/api/*` is not reachable from the host.
The source address itself is not written to the log, so the exact address the daemon sees (the Docker gateway) is not shown.

Not verified: M5 (idle timer on a live daemon; the logic is covered by a mock-based test).

## 7. Open questions

None.

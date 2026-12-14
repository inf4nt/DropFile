# Spec: the rate limiter is a fuse, not DoS protection

Status: implemented (documentation only). No code change.

## 1. Context

`AUDIT.md` finding 2.1 reports that `GlobalRateLimitingFilter` takes a permit before the request body is read and releases it only when the async request completes. A few connections that send no body hold all permits (4 for the handshake endpoints, 20 for the tunnel, 20 for quickshare) for up to 30 seconds, and legitimate requests get 429. Findings 6.1 (UDP datagram flood), 6.2 (growth of the replay-protection map) and scenario 2 of 4.3 (slow readers holding quickshare permits) describe the same kind of problem: a party that wants to overload the node can.

The audit suggests per-IP limits and reading the body before taking a permit.

## 2. Decision

DropFile does not defend against deliberate denial of service, and the documentation says so. The semaphores stay as they are.

Reasoning:

- The daemon is meant to run on one CPU and 256 MB (the launcher defaults). In the maintainer's measurements the limit is the network, not the CPU or the heap: adding CPU and memory raised the speed only until the network card became the limit, and two Android devices running the daemon in Termux over Wi-Fi 6 reached 150-200 MB/s. The semaphores exist as a fuse that keeps one CPU from being overloaded by honest bursts. They count every request, including invalid and unauthenticated ones. This is known and accepted.
- The project is a personal file exchange, not an industrial service. There is no task to resist DDoS.
- A real defense against deliberate flooding sits in front of the daemon. Per-IP limits do not work here: behind a Cloudflare Tunnel every request comes from loopback, and `X-Forwarded-For` cannot be trusted (finding 2.2).
- A "verify you are human" challenge does not fit either: daemons and `curl`-style quickshare clients are not browsers and cannot pass it.

## 3. Requirements

| # | Requirement |
|---|---|
| R1 | `README.md`, "Security model and limitations" lists denial of service among the things DropFile does not protect against. It states that the rate limiter is a set of global semaphores that count every request, including failed and unauthenticated ones, that it protects one CPU from honest overload, and that anyone who can reach the port can deny service by holding the permits or the connections. |
| R2 | The same section says what to do when the port is exposed: put a reverse proxy, firewall or Cloudflare in front of it with rate-limiting and WAF rules. It says that a human-verification challenge does not suit daemon and `curl` clients. |
| R3 | `CLAUDE.md` says that the rate limiter is a fuse and that deliberate overload is accepted by design, so audits and reviews do not raise it again and nobody "fixes" it with per-IP limits. |
| R4 | `AUDIT.md` closes 2.1, 6.1 and 6.2 as documented and accepted. Scenario 2 of 4.3 is marked as accepted; 4.3 stays open for scenario 1 (`quickshare rm` does not stop transfers that already started). The tracker counts match the checklist. |
| R5 | The code does not change. The mechanisms described in 2.1, 6.1 and 6.2 stay as they are. |

Out of scope: per-IP limits, reading the body before taking a permit, a shorter body-read deadline, a UDP rate limit, a size cap or periodic purge for the replay-protection map, a Cloudflare configuration guide.

## 4. Design

Documentation only.

- README: one bullet in the list of what DropFile does not protect against, with the advice for an exposed port.
- CLAUDE.md: one paragraph in the "Daemon HTTP surface" section, next to the description of the filters.
- AUDIT.md: tracker, status lines of 2.1, 6.1, 6.2 and 4.3, and the open counts.

Possible later improvements, if the port is ever exposed directly: a short body-read deadline (as torrent clients limit handshake time), a cap on connections per address, a UDP rate limit. They are not planned.

## 5. Tasks

1. README: add the bullet.
2. CLAUDE.md: add the paragraph.
3. AUDIT.md: close 2.1, 6.1, 6.2; mark scenario 2 of 4.3 as accepted; update the counts.
4. Run `mvn clean verify`, then `/verify-spec`.

## 6. Tests

None: no code changes.

## 7. Documentation

`README.md`, `CLAUDE.md` and `AUDIT.md`, as above.

## 8. Run results

- No code changed, so `mvn clean verify` was not run for this spec. The last full run (416 tests, no failures) was on the code as it is now.
- `/verify-spec`, run 1: spec-reviewer FAIL (the README said a stalled request holds its permit up to 30 seconds, which is false for quickshare), docs-reviewer FAIL (the same statement; the spec and the README gave different throughput figures). Both are fixed.
- `/verify-spec`, run 2: spec-reviewer PASS, docs-reviewer PASS. Both raised one minor point (the spec pointed to throughput figures in the README that are not there); the pointer is removed.

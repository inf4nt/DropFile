# Security review

Reviewed on 2026-12-11. Scope: current working-tree changes, including multicast producer lifecycle synchronization and the domain-separated RSA signing API.

## Finding

- **Severity:** Low
- **Location:** `dropfile-common/src/main/java/com/evolution/dropfile/common/crypto/CryptoRSA.java:31-58`
- **Issue:** Removing the previous two-argument `sign(byte[], PrivateKey)` and `verify(byte[], byte[], PublicKey)` overloads breaks source and binary compatibility for downstream callers. Mixed-version daemons also cannot verify each other's multicast or handshake signatures because legacy peers sign only the payload, while updated peers sign the domain information followed by the payload.
- **Confidence:** 9/10
- **Suggested action:** Coordinate peer upgrades as a protocol rollout. If downstream source compatibility is required, retain deprecated overloads for migration, but keep new discovery and handshake traffic on domain-separated APIs.

No additional security vulnerabilities were identified in the reviewed changes. No build or tests were run.

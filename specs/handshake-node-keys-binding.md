# Spec: handshake node keys are bound to the exchange

Status: implemented. `HandshakeNodeKeysBindingTest` and the existing handshake tests pass.

## 1. Context and problem

In the first handshake (`POST /s/h`) the server returns `NodeKeys`: its node identity public key and a signature made with the node identity private key (label `HANDSHAKE_NODE_KEYS_REQUEST_RESPONSE`). The signature used to cover only `{publicKey}`, and the client verified it with the public key taken from the same payload.

That blob proved nothing about the current exchange. Anyone who had received it once could put it into another response, so a malicious peer could show the node key of another node. The README said the node identity "signs the node keys in the handshake response", which suggested more than the blob gave.

The finding is 1.1 in `AUDIT.md`.

### Decisions (and why)

- **Bind the node keys to the exchange, not to the access key.** The access key stays the only authenticator of the first connection (see the trust model in `CLAUDE.md`). This change does not try to defend against a leaked access key.
- **Two bound values are enough.**
  - The server's per-peer RSA public key. The whole response payload is signed with the matching private key, so everything inside the payload (DH key, salts, request id) is tied to it. Whoever answers must hold that key.
  - The client's DH public key from the request. The client generates it anew for every handshake, so a node keys blob made for another exchange does not fit.
- **No `requestId` and no server DH key in the node keys.** The request id is chosen by the requester, so it adds no protection, and the server DH key is already covered by the RSA signature of the response.
- **Relaying stays possible, and that is fine.** A peer can forward another node's whole response. The relay does not learn the tunnel keys and cannot read or change the traffic, and the peer on the other end really holds the node key it shows.
- **No new messages and no new crypto operations.** The existing signature gets different content.
- **No backward compatibility** (see `CLAUDE.md`). The payload format changes directly.

## 2. Requirements

| # | Requirement |
|---|---|
| M1 | `HandshakeResponseDTO.NodeKeysPayload` is `(byte[] publicKey, byte[] serverPublicKeyRSA, byte[] clientPublicKeyDH)`. Every field is non-null. |
| M2 | `HandshakeFacade.handshake` fills `serverPublicKeyRSA` with the public key of the per-peer RSA pair it generated for this exchange (the one that signs the response payload), and `clientPublicKeyDH` with `publicKeyDH` from the decrypted request. |
| M3 | The node keys signature keeps the label `HANDSHAKE_NODE_KEYS_REQUEST_RESPONSE` and is made with the node identity private key. |
| M4 | After verifying the node keys signature, `ApiHandshakeFacade.handshake` checks that `serverPublicKeyRSA` equals `responsePayload.publicKeyRSA()` and that `clientPublicKeyDH` equals the DH public key it sent. A mismatch throws `SecurityException`. The comparison is constant-time (`MessageDigest.isEqual`). |
| M5 | When any check of the response fails, the client stores nothing: no `TrustedOut`, no session. |
| M6 | The session handshake (`/s/h/s`), the readiness handshake (`/s/h/r`), multicast discovery and the tunnel are unchanged. |

### Scenarios

| # | Scenario | Result |
|---|---|---|
| S1 | A server answers with node keys made for this exchange. | The handshake completes. |
| S2 | The node keys carry another server RSA key than the response. | `SecurityException`, nothing stored. |
| S3 | The node keys carry another client DH key than the request. | `SecurityException`, nothing stored. |
| S4 | The node keys are signed by a key other than the `publicKey` in the payload. | Signature check fails, nothing stored. |
| S5 | A peer forwards another node's whole response. | Accepted. The client talks to the node that really holds the keys. |

## 3. Design

`HandshakeFacade.handshake` already creates `rsaKeyPair` and `dhKeyPair` before it builds the node keys payload, so the change is local: pass `rsaKeyPair.getPublic().getEncoded()` and `requestPayload.publicKeyDH()` to the new record fields.

`ApiHandshakeFacade.handshake` already holds `dhKeyPair` (its own DH key pair) and `responsePayload`. The two comparisons go right after the existing `requestId` check.

Files: `HandshakeResponseDTO`, `HandshakeFacade`, `ApiHandshakeFacade`.

## 4. Tasks

1. Change `NodeKeysPayload` (M1).
2. Fill the new fields on the server (M2).
3. Add the two checks on the client (M4).
4. Add `HandshakeNodeKeysBindingTest` (section 6).
5. Update `README.md`, `CLAUDE.md` and `AUDIT.md` (section 5).

## 5. Documentation

- `README.md`, "Cryptographic Lifecycle": the sentence about the node identity signing the node keys in the handshake response is now accurate. Leave it as it is, or add that the signature covers the server's per-peer RSA key and the client's DH key.
- `CLAUDE.md`, "Handshake and tunnel": the trust model paragraph and the "Accepted by design" list stay. Do not add this binding to the accepted list; it is a fix, not an accepted risk.
- `AUDIT.md`: 1.1 is marked fixed in the tracker and in its section, and the open count is low: 13.

## 6. Tests

`HandshakeNodeKeysBindingTest` starts one real daemon as the client and a fake server (JDK `HttpServer`) that builds handshake responses with real cryptography and deliberately wrong node keys.

| Test | Covers |
|---|---|
| `acceptsNodeKeysBoundToTheExchange` | S1, and shows the fake server is valid |
| `rejectsNodeKeysBoundToAnotherServerRsaKey` | S2, M5 |
| `rejectsNodeKeysBoundToAnotherClientDhKey` | S3, M5 |
| `rejectsNodeKeysSignedByAnotherKeyThanTheOneInThePayload` | S4, M5 |

S5 has no automated test. The existing `TwoDaemonHandshakeIntegrationTest` covers the normal handshake between two real daemons.

## 7. Acceptance criteria

- `mvn -pl dropfile-daemon -am test` passes, including `HandshakeNodeKeysBindingTest`, `TwoDaemonHandshakeIntegrationTest`, `ServerHandshakeRestControllerIntegrationTest` and `ServerHandshakeFailureIntegrationTest`.
- A client that receives node keys bound to another exchange stores no trust data.

## 8. Open questions

None.

### Run results

- With the two client checks of M4 disabled, `rejectsNodeKeysBoundToAnotherServerRsaKey` and `rejectsNodeKeysBoundToAnotherClientDhKey` fail. `rejectsNodeKeysSignedByAnotherKeyThanTheOneInThePayload` still passes, because the existing signature check catches it. The checks were restored afterwards.
- `mvn clean verify` on the whole repository passes: 416 tests, no failures, no errors, none skipped.
- Not run: a handshake between two real daemon processes started by hand with the CLI.

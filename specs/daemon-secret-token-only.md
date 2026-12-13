# Spec: DaemonSecret keeps only the token

Status: implemented. `mvn clean verify` passes.
Requires [node-identity-store.md](node-identity-store.md) to be implemented first.

## 1. Context and problem

`DaemonSecret` (`.daemon.bin`) holds the control-plane token and the node RSA key pair (`publicKey`, `privateKey`). After [node-identity-store.md](node-identity-store.md) the key pair has its own store, `NodeIdentityStore`. This spec removes the keys from `DaemonSecret` and moves every reader of the keys to `NodeIdentityStore`.

## 2. Decision

`DaemonSecret` keeps one field, `daemonToken`. `DaemonSecretStore` keeps its name and its place in `dropfile-store`. All code that reads the node keys reads them from `NodeIdentityStore`.

## 3. Requirements

| # | Requirement |
|---|---|
| M1 | `DaemonSecret` is a record with one field, `UUID daemonToken`, with `Objects.requireNonNull` in the constructor. `publicKey`, `privateKey` and `@With` are removed. |
| M2 | `DaemonSecretsSingleValueStoreInitializationProcedure` saves a new `DaemonSecret` with a new random token on every run. It does not read the store and does not generate keys. |
| M3 | `HandshakeFacade` takes the node keys from `NodeIdentityStore` and no longer depends on `DaemonSecretStore`. |
| M4 | `DiscoveryMulticastListener` and `DiscoveryMulticastProducer` take the node keys from `NodeIdentityStore` and no longer depend on `DaemonSecretStore`. |
| M5 | `TokenService` and the CLI (`DaemonClient`) keep reading the token from `DaemonSecretStore`. The CLI does not use `NodeIdentityStore`, and its configuration does not change. |
| M6 | After the change, no class outside `NodeIdentityStore` and its procedure reads or writes the node RSA keys, and the keys are no longer in `.daemon.bin`. |
| M7 | Behavior of the handshake, the tunnel and multicast discovery is unchanged. |

Out of scope: renaming `DaemonSecret` or `DaemonSecretStore`, changes to handshake, tunnel or multicast logic, changes to the CLI.

## 4. Design

- **`dropfile-store`:** `DaemonSecret` loses two fields and `@With`.
- **`dropfile-daemon`:**
  - `DaemonSecretsSingleValueStoreInitializationProcedure`: `store.save(new DaemonSecret(UUID.randomUUID()))`, with a log line. No `get()`, no branches. `CryptoRSA` is no longer imported.
  - `HandshakeFacade`: replace the `DaemonSecretStore daemonSecretStore` field with `NodeIdentityStore nodeIdentityStore`. The two places that read `publicKey()` and `privateKey()` (around lines 112 and 120) read them from `nodeIdentityStore.getRequired()`.
  - `DiscoveryMulticastListener` (line 61) and `DiscoveryMulticastProducer` (line 96): same replacement; the local variable is a `NodeIdentity`.
  - `TokenService`: unchanged, it reads `daemonToken()`.
- **Tests that read the keys from `DaemonSecretStore`** switch to `NodeIdentityStore`:
  - `ServerHandshakeRestControllerIntegrationTest` (lines about 75, 214-216, 301-309);
  - `TwoDaemonHandshakeIntegrationTest` (lines about 168-172, 215-230).
  
  Tests that only read the token (`TwoDaemonHandshakeIntegrationTest` line 116, `TwoDaemonTunnelDownloadIntegrationTest`) are unchanged.

## 5. Tasks

1. Reduce `DaemonSecret` to the token.
2. Simplify `DaemonSecretsSingleValueStoreInitializationProcedure`.
3. Switch `HandshakeFacade`, `DiscoveryMulticastListener` and `DiscoveryMulticastProducer` to `NodeIdentityStore`.
4. Switch the two integration tests that read the keys.
5. Add the unit test from section 6.
6. Run `mvn clean verify`, then `/verify-spec`.

## 6. Tests

- Existing integration tests stay green and cover M3, M4 and M7: `TwoDaemonHandshakeIntegrationTest` (handshake, session renewal, key stability after the handshake), `ServerHandshakeRestControllerIntegrationTest`, `ServerHandshakeFailureIntegrationTest`, `TwoDaemonTunnelDownloadIntegrationTest`.
- The key-stability assertions in the two integration tests now compare the keys from `NodeIdentityStore`.
- New `DaemonSecretsSingleValueStoreInitializationProcedureTest` with a Mockito mock of `DaemonSecretStore`:

| # | Case | Expectation |
|---|---|---|
| T1 | `init()` on an empty store | `save` is called once with a `DaemonSecret` whose token is not null. |
| T2 | `init()` twice | Two `save` calls with different tokens. |
| T3 | `init()` | `get()` is never called (`verify(store, never()).get()`). |
| T4 | `DaemonSecret` constructor with a `null` token | `NullPointerException`. |

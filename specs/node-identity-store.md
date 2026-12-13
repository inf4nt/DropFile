# Spec: NodeIdentityStore

Status: implemented. `mvn clean verify` passes.

## 1. Context

This spec adds a separate store for the node RSA key pair, `NodeIdentityStore`.

## 2. Decision

Add `NodeIdentityStore`, a persistent, encrypted, cacheable `SingleValueStore` holding one `NodeIdentity` (an RSA public and private key). It is built the same way as `DaemonSecretStore`. An initialization procedure creates the identity if the store is empty.

## 3. Requirements

| # | Requirement |
|---|---|
| N1 | `NodeIdentity` is a record with two fields, `byte[] publicKey` and `byte[] privateKey`. Both are RSA keys as returned by `CryptoRSA.generateKeyPair()` (`getEncoded()`: X.509 for the public key, PKCS#8 for the private key). |
| N2 | The record constructor calls `Objects.requireNonNull` for both fields, as `DaemonSecret` does. |
| N3 | `NodeIdentityStore` extends `SingleValueStore<NodeIdentity>`. Implementations: `DefaultNodeIdentityStore` (over `KeyValueStore`) and `NodeIdentityStoreCacheable` (over `CacheableKeyValueStore`), like the `DaemonSecret*` classes. |
| N4 | The daemon wires `NodeIdentityStore` as a file-backed cacheable store (`CacheableFileKeyValueStore`) over `CryptoFileOperations`, serialized as JSON. The file is `.node.identity.bin` in the secrets directory (`dropfile.daemon.daemon-secrets.directory`), provided by a new `FileProvider` bean. |
| N5 | `NodeIdentityStoreInitializationProcedure` implements `SingleValueStoreInitializationProcedure`. If `store.get()` is empty, it generates a key pair with `CryptoRSA.generateKeyPair()` and saves a `NodeIdentity`. If a value exists, it does nothing: it never calls `save`, so an existing identity is never replaced. |
| N6 | If the file exists but cannot be read (corrupted, edited by hand, wrong seed), `store.get()` throws and the procedure lets the exception propagate. Startup fails. The procedure never generates a new identity in that case, because that would silently reset the node's identity and break every trust relation. |
| N7 | The procedure is a Spring `@Component` in the daemon (`bootstrap/procedure`), like the existing ones. No `@Order` is needed: store initialization order is arbitrary. |

Out of scope: checking that the public key matches the private key, key rotation.

## 4. Design

- **`dropfile-store`, new package `com.evolution.dropfile.store.identity`:** `NodeIdentity`, `NodeIdentityStore`, `DefaultNodeIdentityStore`, `NodeIdentityStoreCacheable`. They mirror `store/secret`.
- **`dropfile-daemon`:**
  - `DropFileDaemonConfiguration`: a `FileProvider nodeIdentityFileProvider` (`.node.identity.bin` in `daemonSecretsDirectoryProvider`) and a `NodeIdentityStore nodeIdentityStore` bean, built like `daemonSecretStore`.
  - `bootstrap/procedure/NodeIdentityStoreInitializationProcedure`, a `@Component`. Procedures belong to the client of the store, not to the store: `dropfile-store` provides the stores and the `SingleValueStoreInitializationProcedure` interface, and does not know how or when a client runs its procedures. This is also why the existing procedures live in the daemon.
- **Path protection:** `SafePathResolverHelper` protects the whole secrets directory, so the new file is covered without changes. Verify this in the task list.
- **Procedure behavior:**
  - empty store: log "No node identity found. Initializing", generate, save;
  - store has a value: do nothing (no `save`, no log noise beyond debug);
  - `get()` throws: propagate.

## 5. Tasks

1. Add the four classes in `dropfile-store/identity`.
2. Add the file provider and the store bean to `DropFileDaemonConfiguration`.
3. Add `NodeIdentityStoreInitializationProcedure`.
4. Write the unit tests from section 6.
5. Confirm `SafePathResolverHelper` covers the new file.
6. Run `mvn clean verify`, then `/verify-spec`.

## 6. Tests

`NodeIdentityStoreInitializationProcedureTest` in `dropfile-daemon`, with a Mockito mock of `NodeIdentityStore`:

| # | Case | Expectation |
|---|---|---|
| T1 | `get()` returns empty | `save` is called once with a `NodeIdentity` whose keys are non-empty and parse as RSA keys (`CryptoRSA`). |
| T2 | `get()` returns an existing identity | `save` is never called (`verify(store, never()).save(any())`). |
| T3 | The procedure runs twice, with a store that returns what was saved | The second run does not call `save`; the identity from the first run is unchanged. |
| T4 | `get()` throws | The exception propagates out of `init()` and `save` is never called. |
| T5 | `NodeIdentity` constructor with a `null` public or private key | `NullPointerException`. |

`NodeIdentityStoreFileIntegrationTest` builds the store the way `DropFileDaemonConfiguration` does (`CacheableFileKeyValueStore` over `CryptoFileOperations`) in a temporary directory:

| # | Case | Expectation |
|---|---|---|
| T6 | Save an identity, read it with a new store instance | The keys are equal, and the file does not contain the JSON field names (it is encrypted). |
| T7 | Overwrite the file with garbage, call `get()` | `get()` throws; it does not return an empty value. |
| T8 | The procedure runs on a garbage file | `init()` throws and the file is unchanged. |
| T9 | The procedure runs twice on a real file | The keys from the first run are unchanged after the second. |

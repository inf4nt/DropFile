# Backlog

Features, bug fixes and technical work that are planned but not done. Security findings are not tracked here: they live in `AUDIT.md`.

Each item has a type (`feature`, `bug`, `tech`) and a status. A finished item is not deleted: it is checked off and gets the commit that closed it.

## Tracker

Open: 5.

- [ ] 1. e2e module with Testcontainers, run by hand and by CI (tech)
- [ ] 2. A rejected quickshare download leaves no log line (bug)
- [ ] 3. Release builds run the whole test suite again in every target (tech)
- [ ] 4. Run the whole test suite on Linux from a Windows machine (tech)
- [ ] 5. A convenient way to connect with an access key (feature)

## Items

### 1. e2e module with Testcontainers, run by hand and by CI (tech)

The tests that need a symbolic link are skipped on Windows without Developer Mode (`SymbolicLinkReplacementTest`), and no test drives the daemon through HTTP the way an attacker would. A separate module would start the daemon from the built jars in a container and play the scenarios that were reproduced by hand for audit 3.2 and 3.4.

- The module is not in the root `<modules>`. It is in a Maven profile `e2e` (`mvn -Pe2e verify`), so `mvn clean verify`, the pre-commit hook and the release Dockerfiles do not see it. The release Dockerfiles copy the module `pom.xml` files one by one, so a module in the root would break them.
- The image needs two Linux users (V, who shares, and M, who has write access to the shared directory), which `docker/Dockerfile` does not have, so the test builds its own image.
- First scenarios: the symlink swap against the tunnel (3.2), the symlink swap against a quickshare link (3.4), and a control run without a swap. The first pairing sometimes answers 404, so the tests need a waiting retry or they will flake.
- CI: a new job `e2e` next to `test`, in parallel, on `ubuntu-latest` (Docker is there). `release` gets `needs: [test, e2e]`, so a broken protection does not reach the nightly build. Longer build time is accepted.
- Later step: run the e2e against the `dropfile-linux-x64.tar.gz` archive instead of the jars, so the launchers and the bundled JRE are tested too. That splits the pipeline into build, e2e and publish.
- Docs: `development/README.md` and `CLAUDE.md` ("Build & test") get the command.

### 2. A rejected quickshare download leaves no log line (bug)

`GlobalControllerExceptionHandler` answers 404 to any exception on a request outside `/api` and logs nothing for it. When `ServerQuickShareRestController.validateSharedPath` rejects a link (a symlink put in place of the file, the file moved into the config directory, the file deleted), the peer gets a bare 404 and the owner sees nothing in the log.

Proposal: a `log.warn` with the link id and the reason in `validateSharedPath` before it throws, without the full stack trace. Check what 2.3 in `AUDIT.md` decided about logging for unauthenticated requests, so this stays consistent with it.

### 3. Release builds run the whole test suite again in every target (tech)

Each `release/Dockerfile.release.*` runs `mvn -pl <module> install` for `dropfile-common`, `dropfile-store`, `dropfile-cli` and `dropfile-daemon`, and `install` runs the tests. `release` in the workflow runs 4 targets after the `test` job has already run the same tests, so the same suite runs 5 times per push. The first `RUN mvn clean verify --fail-never` only warms the dependency cache (only the `pom.xml` files are copied at that point), but `--fail-never` would also hide a real failure if sources were there.

Proposal: pass `-DskipTests` to the `install` steps of the release Dockerfiles, since `release` already `needs: test`. Check that building a release locally with `release.<target>.sh` is still wanted to run the tests; if so, keep a switch.

### 4. Run the whole test suite on Linux from a Windows machine (tech)

Local `mvn clean verify` on Windows skips the 9 symbolic link tests, so a regression in link handling shows up only in CI. Two ways to get them locally: turn on Developer Mode in Windows, or run the suite in a Linux container:

```sh
docker run --rm -v "${PWD}:/src:ro" -v dropfile-m2:/root/.m2 maven:3.9.13-amazoncorretto-25-alpine sh -c "cp -r /src /build && cd /build && rm -rf */target && mvn -B clean verify"
```

Proposal: put it into `development/` as a script next to the other development scripts, with a line in `development/README.md`. It may become unnecessary once item 1 is done.

### 5. A convenient way to connect with an access key (feature)

Make `dropf connections connect` convenient again. Today the user takes the command from the QR code (or copies it) and then has to type the access key by hand: the command ends with `--secret`, and the program asks `Access key:`. Before the fix for audit 5.3 one scan or one paste was enough, so the extra step is a consequence of that fix.

Constraint: the key must not come back into the process arguments or into the shell history, because shared machines are supported (see `CLAUDE.md`, "Machines shared with other users").

---
name: release
description: Prepare a release build. Bumps the minor version in every pom.xml (for example 1.39.0 to 1.40.0) and runs `mvn clean install`. Use when the user types /release or asks to bump the version and build.
disable-model-invocation: true
---

# release

## Steps

1. **Read the current version** from the project's own `<version>` in the root `pom.xml` (not the Spring Boot parent's version). It has the form `MAJOR.MINOR.PATCH`.

2. **Compute the new version:** `MINOR + 1`, `PATCH = 0`. Example: `1.39.0` becomes `1.40.0`. Tell the user both versions.

3. **Replace the version in all five poms:** `pom.xml`, `dropfile-common/pom.xml`, `dropfile-store/pom.xml`, `dropfile-daemon/pom.xml`, `dropfile-cli/pom.xml`.
   - Change only the project's own `<version>` element. Do not touch the `<parent>` version of `spring-boot-starter-parent` or any dependency version.
   - Inter-module dependencies use `${project.version}` and need no change.

4. **Check that nothing was missed:** search the repository for the old version (`git grep -n "<old version>"`). Every hit in a `pom.xml` must be gone. A hit elsewhere (docs, scripts) is reported to the user, not edited on your own.

5. **Run `mvn clean install` from the repository root.** Report the real result: modules built, tests run, failures. If the build fails, stop and show the failure; do not change the version back unless the user asks.

6. **Report** the old and new versions, the build result, and the jars in `dropfile-daemon/target/` and `dropfile-cli/target/`.

## Rules

- Only the minor version is bumped. For a major or patch bump the user gives the version explicitly.
- Do not commit, tag or push.
- Do not touch `release/` scripts or the GitHub workflow.

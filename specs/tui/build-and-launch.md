# Spec: TUI build and launch

Status: in progress (2026-12-31, revised 2027-01-01). Implemented through stage: 11 of 12.

Everything outside the Java code of `dropft`: Maven modules, the jar, release archives, launchers, settings, Docker, install scripts and documents. Decisions about the code are in [architecture.md](architecture.md).

Line numbers belong to commit `12abe471`. A number in the "Stage" column is the stage of [implementation-plan.md](implementation-plan.md) that makes the change; a file marked "new" does not exist before that stage.

What was tried and what was not. The pom of section 2 was built in throw-away projects: as it is printed there, with only the classes of stage 1, and with the later additions and the sections that were written. Both jars were run in a Windows pseudo console with both backends, with and without Spring AOT; on Linux and macOS neither was run. **The launchers of section 5 and the Docker wrapper of section 9 were never run.** They follow `dropf` line by line where they can; stage 11 has to test them.

## 1. All files that change

| File | Stage | Change |
|---|---|---|
| `pom.xml` | 1, 2 | modules `dropfile-tui`, `dropfile-client` (section 2) |
| `dropfile-tui/pom.xml` | 1 (new), 3, 6 | section 2 |
| `dropfile-client/pom.xml` | 2 (new) | section 2 |
| `dropfile-cli/pom.xml` | 2 | section 2 |
| `dropfile-cli/src/main/java/com/evolution/dropfilecli/client/DaemonClient.java` | 2 | moves to `dropfile-client` (`architecture.md`, section 4) |
| `dropfile-cli/src/main/java/com/evolution/dropfilecli/config/DropFileCliConfiguration.java` | 2 | `architecture.md`, section 4 |
| `dropfile-cli/src/main/java/com/evolution/dropfilecli/command/AbstractCommandHttpHandler.java`, `.../command/daemon/DaemonStartCommand.java` | 2 | the import of `DaemonClient` |
| `dropfile-tui/src/main/resources/logback.xml` | 1 (new) | `architecture.md`, section 7 |
| `dropfile-tui/src/main/resources/application.properties` | 3 (new) | section 6 |
| `release/Dockerfile.release.linux.x64`, `.macos.x64`, `.windows.x64`, `.portable` | 1, 2, 11 | section 4 |
| `docker/Dockerfile` | 2, 11 | section 9 |
| `docker/dropfile-tui.docker.wrapper.sh` | 11 (new) | section 9 |
| `development/dev-tui.sh`, `development/dev-tui.cmd` | 1 (new) | section 8 |
| `release/unix/dropft`, `release/windows/dropft.cmd`, `release/portable/bin/dropft`, `release/portable/bin/dropft.cmd` | 11 (new) | section 5 |
| `release/portable/installer/linux/nano-install.sh`, `release/portable/installer/termux/nano-install.sh` | 11 | section 10 |
| `dropfile-tui/src/main/resources/META-INF/licenses/` | 11 (new) | section 4 |
| `development/README.md` | 1 | section 11 |
| `CLAUDE.md` | 1, 2, 3, 11 | section 11 |
| `README.md` in the root | 11 | section 11 |
| `AUDIT.md` | 2 | section 11 |

Files that do not change: `.github/workflows/ci-cd.yml` (it runs `mvn clean verify` and the four release scripts, both pick up the new modules), `release/release.*.sh`, `release/release.windows.x64.bat`, `docker/build.run.sh`, both compose files, `release/portable/installer/termux/full-install.sh` (it ends with `nano-install.sh`), everything of the daemon.

## 2. Maven modules

**Root `pom.xml`** (lines 13-18): `<module>dropfile-client</module>` after `dropfile-store`, `<module>dropfile-tui</module>` after `dropfile-cli`.

**`dropfile-client/pom.xml`**: like `dropfile-store/pom.xml`, with `dropfile-client` as artifact id, name and description, and these dependencies: `dropfile-common` and `dropfile-store` (version `${project.version}` through properties, as in `dropfile-cli/pom.xml:21-22`), `lombok` (optional), `jackson-databind`; for tests `org.junit.jupiter:junit-jupiter` and `org.assertj:assertj-core`. No Spring dependency; the parent stays `spring-boot-starter-parent`, because it manages the versions.

**`dropfile-cli/pom.xml`**: the dependency `dropfile-store` (lines 36-41) and the property `dropfile.store.version` (line 22) are replaced by the same for `dropfile-client`. The store comes along with it.

**`dropfile-tui/pom.xml`** in stage 1. It is `dropfile-cli/pom.xml` with other dependencies and one more manifest entry:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>4.1.0</version>
        <relativePath/> <!-- lookup parent from repository -->
    </parent>
    <groupId>com.evolution</groupId>
    <artifactId>dropfile-tui</artifactId>
    <version>1.40.0</version>
    <name>dropfile-tui</name>
    <description>dropfile-tui</description>
    <properties>
        <java.version>25</java.version>
        <tamboui.version>0.7.0</tamboui.version>
        <dropfile.common.version>${project.version}</dropfile.common.version>
    </properties>
    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter</artifactId>
        </dependency>
        <dependency>
            <groupId>com.evolution</groupId>
            <artifactId>dropfile-common</artifactId>
            <version>${dropfile.common.version}</version>
        </dependency>
        <dependency>
            <groupId>dev.tamboui</groupId>
            <artifactId>tamboui-toolkit</artifactId>
            <version>${tamboui.version}</version>
        </dependency>
        <dependency>
            <groupId>dev.tamboui</groupId>
            <artifactId>tamboui-panama-backend</artifactId>
            <version>${tamboui.version}</version>
        </dependency>
        <dependency>
            <groupId>dev.tamboui</groupId>
            <artifactId>tamboui-jline3-backend</artifactId>
            <version>${tamboui.version}</version>
        </dependency>
        <dependency>
            <groupId>org.projectlombok</groupId>
            <artifactId>lombok</artifactId>
            <optional>true</optional>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>dev.tamboui</groupId>
            <artifactId>tamboui-core</artifactId>
            <version>${tamboui.version}</version>
            <classifier>test-fixtures</classifier>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-jar-plugin</artifactId>
                <configuration>
                    <archive>
                        <manifestEntries>
                            <Implementation-Version>${project.version}</Implementation-Version>
                            <Enable-Native-Access>ALL-UNNAMED</Enable-Native-Access>
                        </manifestEntries>
                    </archive>
                </configuration>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-compiler-plugin</artifactId>
                <configuration>
                    <annotationProcessorPaths>
                        <path>
                            <groupId>org.projectlombok</groupId>
                            <artifactId>lombok</artifactId>
                        </path>
                    </annotationProcessorPaths>
                </configuration>
            </plugin>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
                <executions>
                    <execution>
                        <goals>
                            <goal>process-aot</goal>
                        </goals>
                    </execution>
                </executions>
                <configuration>
                    <excludes>
                        <exclude>
                            <groupId>org.projectlombok</groupId>
                            <artifactId>lombok</artifactId>
                        </exclude>
                    </excludes>
                </configuration>
            </plugin>
        </plugins>
    </build>

</project>
```

Later additions:

| Stage | Dependency | Why |
|---|---|---|
| 3 | `com.evolution:dropfile-client` | client, probe, starter |
| 3 | `com.fasterxml.jackson.core:jackson-databind`, `com.fasterxml.jackson.datatype:jackson-datatype-jsr310` (versions from the parent) | the shared `ObjectMapper` |
| 6 | `com.google.zxing:core` 3.5.3, as in `dropfile-cli/pom.xml:20`, `:25-29` | QR code |

What to know about it:

- `Enable-Native-Access` keeps the JVM from printing a warning when the Panama backend calls the operating system. The entry is still there in the finished jar.
- `process-aot` generates the bean definitions that the launchers switch on (`architecture.md`, section 2.2). To do that it calls `main` without arguments during the build, where there is no terminal (`architecture.md`, section 5.4).
- The artifact `tamboui-core` with the classifier `test-fixtures` holds `TestBackend`, a terminal in memory for two tests.
- `spring-boot-starter-test` brings JUnit and AssertJ. It brings Mockito too, which is not used.

## 3. The jar

| Option | For | Against |
|---|---|---|
| **A Spring Boot jar with nested jars, as the CLI has** | One file, `java -jar`. The plugin, the manifest and the way into the archives are known here. Both TamboUI backends start from it. | 15.4 MB at the end, 12.1 MB in stage 1. Its loader opens 36 nested jars at every start. |
| The same jar, unpacked with `java -Djarmode=tools -jar ... extract` | First frame after 0.71 s instead of 0.88 s. | A folder of libraries in every archive, or a step that unpacks on the first start as in `release/unix/dropf:34`. |
| One jar with all classes (`maven-shade-plugin`) | No loader. | The files by which Spring and the backends find their parts have to be merged, and no other module does it. |
| Native image | Starts at once, needs no Java. | It does not run in Termux (`BACKLOG.md` item 20), needs one build per platform, and the releases carry a Java runtime anyway. |

**Chosen: the Spring Boot jar.** The second option is a part of open question 6 in [README.md](README.md).

`mvn package` leaves two files in `dropfile-tui/target/`: `dropfile-tui-1.40.0.jar`, the one that runs, and `dropfile-tui-1.40.0.jar.original` without the libraries. So the pattern `*.jar` finds exactly one file, as in the CLI.

## 4. Release archives

In each of the four Dockerfiles in `release/`; the numbers are lines of `Dockerfile.release.portable`, then of the three others:

| Stage | Where | Add |
|---|---|---|
| 1 | after :5 / :17 | `COPY /dropfile-tui/pom.xml dropfile-tui/pom.xml` |
| 2 | after :4 / :16 | `COPY /dropfile-client/pom.xml dropfile-client/pom.xml` |
| 2 | after :13 / :25 | `COPY dropfile-client/src dropfile-client/src` and `RUN mvn -pl dropfile-client install` |
| 11 | after :17 / :29 | a build stage like the one of the CLI: `FROM build_shared AS build_dropfile_tui`, `COPY /dropfile-tui/src dropfile-tui/src`, `RUN mvn -pl dropfile-tui install` |
| 11 | after :35 / :46 | `COPY /dropfile-tui/src/main/resources/application.properties /dropfile/conf/dropfile-tui.application.properties` |
| 11 | after :37 / :49 | `COPY --from=build_dropfile_tui /dropfile-tui/target/*.jar /dropfile/jars/tui/dropfile-tui.jar` |
| 11 | :43 portable, :54 linux and macos | `dropfile/bin/dropft` in the `chmod +x` |

The two `pom.xml` lines cannot wait: with a module in the root `pom.xml` whose folder is missing in the image, Maven stops and all four archives fail.

The launchers are copied with their folder (`COPY /release/unix`, `/release/windows`, `/release/portable/bin`), so they need no line of their own.

**Tests in the images.** `mvn install` runs the tests as root in Alpine, without a terminal. A test that needs a folder without read permission has to be skipped when the folder can be read anyway; a test that needs a link has to be skipped when it cannot be created (Windows without the privilege). Use an assumption of JUnit for both.

**Licenses.** TamboUI is under the MIT license and JLine under the BSD 3-Clause license; both ask for their text in copies, and their jars do not carry it. `dropfile-tui/src/main/resources/META-INF/licenses/` holds `tamboui-LICENSE.txt` (file `LICENSE` of the tag `v0.7.0` in <https://github.com/tamboui/tamboui>) and `jline-LICENSE.txt` (file `LICENSE.txt` of the tag `jline-3.30.17` in <https://github.com/jline/jline3>).

## 5. Launchers

They are the launchers of `dropf` without the part that makes the class data sharing archive (`release/unix/dropf:28-53`, `release/windows/dropf.cmd:43-68`). A start-up cache for `dropft` is postponed (`architecture.md`, section 2.7), so a launcher starts Java once and writes no file.

One option is new: `-Dspring.aot.enabled=true` makes Spring use the bean definitions that `process-aot` generated. `dropf` does not have it. The first frame of `dropft` comes 0.12 s earlier with it.

### 5.1 Linux and macOS: `release/unix/dropft`

```sh
#!/usr/bin/env sh
set -e

REAL_SCRIPT_PATH=$(realpath "$0" 2>/dev/null || readlink -f "$0")
SCRIPT_DIR=$(dirname -- "$REAL_SCRIPT_PATH")
APPLICATION_HOME=$(dirname -- "$SCRIPT_DIR")

TUI_JAR="$APPLICATION_HOME/jars/tui/dropfile-tui.jar"

JAVA_PATH="$APPLICATION_HOME/runtime/bin/java"
SPRING_APPLICATION_PROPERTIES_PATH="$APPLICATION_HOME/conf/dropfile-tui.application.properties"

DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY="${DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY:-$APPLICATION_HOME/conf}"
DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY="${DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY:-$APPLICATION_HOME/conf}"

DROPFILE_TUI_CPU_COUNT="${DROPFILE_TUI_CPU_COUNT:-1}"
DROPFILE_TUI_RAM_MB_XMX="${DROPFILE_TUI_RAM_MB_XMX:-128}"
DROPFILE_TUI_RAM_MB_XMS="${DROPFILE_TUI_RAM_MB_XMS:-64}"

exec "$JAVA_PATH" \
    "-XX:ActiveProcessorCount=$DROPFILE_TUI_CPU_COUNT" \
    "-Xmx${DROPFILE_TUI_RAM_MB_XMX}m" \
    "-Xms${DROPFILE_TUI_RAM_MB_XMS}m" \
    "-Dspring.aot.enabled=true" \
    "-Ddropfile.home=$APPLICATION_HOME" \
    "-Dspring.config.location=file:$SPRING_APPLICATION_PROPERTIES_PATH" \
    "-Ddropfile.daemon.daemon-secrets.directory=$DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY" \
    "-Ddropfile.daemon.installation-seed.directory=$DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY" \
    -jar "$TUI_JAR" \
    "$@"
```

### 5.2 Windows: `release/windows/dropft.cmd`

```bat
@echo off
setlocal

set "BIN_DIR=%~dp0"
for %%I in ("%BIN_DIR%..") do set "APPLICATION_HOME=%%~fI"

set "TUI_JAR=%APPLICATION_HOME%\jars\tui\dropfile-tui.jar"

set "JAVA_PATH=%APPLICATION_HOME%\runtime\bin\java.exe"
set "SPRING_APPLICATION_PROPERTIES_PATH=%APPLICATION_HOME%\conf\dropfile-tui.application.properties"

IF NOT DEFINED DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY (
    SET "DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY=%APPLICATION_HOME%\conf"
)

IF NOT DEFINED DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY (
    SET "DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY=%APPLICATION_HOME%\conf"
)

IF NOT DEFINED DROPFILE_TUI_CPU_COUNT (
    SET "DROPFILE_TUI_CPU_COUNT=1"
)

IF NOT DEFINED DROPFILE_TUI_RAM_MB_XMX (
    SET "DROPFILE_TUI_RAM_MB_XMX=128"
)

IF NOT DEFINED DROPFILE_TUI_RAM_MB_XMS (
    SET "DROPFILE_TUI_RAM_MB_XMS=64"
)

"%JAVA_PATH%" ^
        "-XX:ActiveProcessorCount=%DROPFILE_TUI_CPU_COUNT%" ^
        "-Xmx%DROPFILE_TUI_RAM_MB_XMX%m" ^
        "-Xms%DROPFILE_TUI_RAM_MB_XMS%m" ^
        "-Dspring.aot.enabled=true" ^
        "-Ddropfile.home=%APPLICATION_HOME%" ^
        "-Dspring.config.location=file:%SPRING_APPLICATION_PROPERTIES_PATH%" ^
        "-Ddropfile.daemon.daemon-secrets.directory=%DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY%" ^
        "-Ddropfile.daemon.installation-seed.directory=%DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY%" ^
        -jar "%TUI_JAR%" ^
        %*
```

Keep this file free of labels and `goto`: Git keeps it with LF line ends and the release archive is built on Linux, so the shipped file has LF, and `cmd` can miss a label in such a file.

### 5.3 Portable: `release/portable/bin/dropft`, `release/portable/bin/dropft.cmd`

The same two files with the difference that `release/portable/bin/dropf` and `dropf.cmd` have from theirs: no `JAVA_PATH`, and `java` from the `PATH` instead.

### 5.4 Variables

| Variable | Default | Meaning |
|---|---|---|
| `DROPFILE_TUI_CPU_COUNT` | `1` | CPUs for the JVM |
| `DROPFILE_TUI_RAM_MB_XMX` | `128` | largest heap in MB |
| `DROPFILE_TUI_RAM_MB_XMS` | `64` | initial heap in MB |
| `DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY`, `DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY` | `<installation>/conf` | as for `dropf` |

The defaults are those of `dropf`. With one CPU the JVM uses its serial collector, and the measurements in this specification were made with these values.

## 6. Settings

`dropfile-tui/src/main/resources/application.properties` (stage 3). The release copies it to `conf/dropfile-tui.application.properties`; the launchers name that file in `spring.config.location`, and it then replaces the one in the jar, as in the other modules.

```properties
dropfile.daemon.daemon-secrets.directory=${user.dir}/conf
dropfile.daemon.installation-seed.directory=${user.dir}/conf
dropfile.daemon.host=127.0.0.1
dropfile.daemon.port=18181
dropfile.tui.daemon.client.http.request-timeout-millis=70000
```

| Key | Environment variable | Meaning |
|---|---|---|
| `dropfile.daemon.daemon-secrets.directory` | `DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY` | folder with `.daemon.bin`, an absolute path |
| `dropfile.daemon.installation-seed.directory` | `DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY` | folder with `.installation.json`, an absolute path |
| `dropfile.daemon.host` | `DROPFILE_DAEMON_HOST` | the daemon accepts only loopback addresses |
| `dropfile.daemon.port` | `DROPFILE_DAEMON_PORT` | port of the daemon |
| `dropfile.tui.daemon.client.http.request-timeout-millis` | `DROPFILE_TUI_DAEMON_CLIENT_HTTP_REQUEST_TIMEOUT_MILLIS` | longest wait for one answer |

A system property wins over an environment variable, and both win over the file, as everywhere in Spring Boot. The variables with a hyphen in `docker/docker-compose.yaml:16-17` work too (tried with the prototype). Refresh periods, the pause after 20 minutes and the smallest terminal size are constants, not settings.

The keys `spring.main.banner-mode` and `logging.level.root` of the CLI are not here on purpose: banner and logging are switched off in the jar, where a file in `conf/` cannot switch them on again (`architecture.md`, section 7).

System properties that only launchers and scripts set:

| Property | Meaning |
|---|---|
| `dropfile.home` | the installation folder; without it `dropft` cannot start the daemon |
| `spring.config.location` | the settings file; without it the one in the jar |
| `spring.aot.enabled` | `true`: use the generated bean definitions; without it `dropft` starts too, 0.12 s slower |

## 7. Arguments, messages and exit codes

`dropft` takes no arguments except these two; everything else happens inside.

| Call or event | Output | Exit code |
|---|---|---|
| `dropft --version` | the version, for example `1.40.0`, to standard output; `development` when it does not run from the jar | 0 |
| `dropft --help` | the two lines below to standard output | 0 |
| any other argument, or more than one | the two lines below to standard error | 2 |
| input or output is not a terminal | "dropft needs a terminal. Its input and output cannot be redirected" to standard error | 1 |
| the start fails | two lines to standard error: "dropft cannot start: <reason>" and "Settings: <file>" | 1 |
| an error ended the running UI | the stack trace to standard error, after the terminal is restored | 1 |
| Ctrl+Q, Ctrl+C, Esc in the menu | nothing | 0 |

```
Usage: dropft [--help | --version]
The terminal interface of DropFile. Everything else is done inside it.
```

The reason of a failed start is the message of the innermost cause. The file is the value of `spring.config.location`, or "the file inside the jar" without one. Seen with the prototype:

| Case | First line |
|---|---|
| the settings file does not exist | `dropft cannot start: Config data resource 'file [<path>]' via location 'file:<path>' cannot be found` |
| a key is missing | `dropft cannot start: Could not resolve placeholder 'dropfile.daemon.host' in value "${dropfile.daemon.host}"` |
| the port is not a number | `dropft cannot start: For input string: "abc"`. It names the value and not the key; the second line says where to look |
| a folder is not absolute | `dropft cannot start: Root path must be absolute. Got relative path: conf` |
| no backend works | `dropft cannot start: No terminal backend works here. panama: <reason>; jline3: <reason>` |

`DropFileTuiApplication.start` works in this order: arguments; the Spring context and with it the settings (from stage 3); the check for a terminal; the UI. So `--version` and `--help` need neither settings nor a terminal and answer without starting Spring.

## 8. Development scripts

`development/dev-tui.sh` and `development/dev-tui.cmd` are copies of `development/dev-cli.sh` and `development/dev-cli.cmd` with these differences:

| In `dev-cli` | In `dev-tui` |
|---|---|
| `dropfile-cli/target/dropfile-cli-*.jar` (`dev-cli.sh:38`, `dev-cli.cmd:22`) | `dropfile-tui/target/dropfile-tui-*.jar` |
| "CLI" and `dropfile-cli` in the messages (`dev-cli.sh:45`, `dev-cli.cmd:24`, `:30`) | "TUI" and `dropfile-tui` |

Instance, port, host and the four `-D` options stay the same. They have an effect from stage 3 on. `dropfile.home` is not set, so `dropft` started this way says that it cannot start the daemon; `development/dev-daemon` does that. Spring AOT is not switched on, as for the CLI.

## 9. Docker

`docker/Dockerfile` builds every module on its own, without the root `pom.xml`.

| Stage | Change |
|---|---|
| 2 | after line 15 the same four lines for `dropfile-client`, ending with `mvn install`, because the CLI needs it |
| 11 | after line 25 the same four lines for `dropfile-tui`, ending with `mvn package`; after line 33 `COPY --from=build /build/dropfile-tui/target/*.jar $WORKDIR_NAME/tui.jar`; the comment in line 35 names both programs |

`docker/dropfile-tui.docker.wrapper.sh` (stage 11):

```sh
#!/bin/sh

docker exec -it dropfile java -jar tui.jar "$@"
```

Port, secrets and seed folder come from the variables of the compose files, which the container passes on (`docker/docker-compose.yaml:13-18`). `dropfile.home` is not set: in the container the daemon is the main process, so there is nothing to start; if it stops, the container stops, and `dropft` with it. The picker shows the files of the container.

## 10. Install scripts

`release/portable/installer/linux/nano-install.sh` and `release/portable/installer/termux/nano-install.sh`, both at the same lines:

- lines 33-34: the link and its message for each of the two names `dropf` and `dropft`;
- line 50: "To start using 'dropf' and 'dropft', please restart Termux.";
- line 56: "You can run: dropf or dropft".

`termux-setup-storage` is not called by the script: it opens a permission dialog of Android, and only the file picker needs it (P21 in `components.md`).

## 11. Documents

A document is corrected in the stage that makes it false.

| File | Stage | Change |
|---|---|---|
| `CLAUDE.md:11` | 1 | `mvn package` builds the jars of the daemon, the CLI and the TUI |
| `CLAUDE.md:30` | 1 | `development/dev-tui.{sh,cmd}` |
| `CLAUDE.md:40`, `:52` | 1 | A third Spring Boot application: `dropfile-tui`, built with the Toolkit of TamboUI, specified in `specs/tui/`, started by `development/dev-tui`, not in the releases yet. The sentence "There is no TUI yet." goes. |
| `CLAUDE.md:120` | 1, 2 | tests are in the new modules too |
| `CLAUDE.md:24`, `:40-52` | 2 | the library `dropfile-client`: `DaemonClient` and the wiring of the token store, without Spring; "All daemon calls go through `client/DaemonClient`" becomes the class in `dropfile-client`; `mvn -am` also after changes in it |
| `CLAUDE.md:56` | 3 | the control plane is used by the CLI and the TUI |
| `CLAUDE.md:52` | 11 | the TUI is in the releases as `dropft` |
| `CLAUDE.md:36` | 11 | `docker/dropfile-tui.docker.wrapper.sh` |
| `CLAUDE.md:89`, `:91` | 11 | `conf/dropfile-tui.application.properties`, for which the same rules hold; `DROPFILE_TUI_*`; the launchers of `dropft` switch Spring AOT on and make no start-up cache |
| `AUDIT.md:210`, `:414` | 2 | the lines of `DaemonClient.java` after the move; then `/verify-audit` |
| `development/README.md:3-13`, `:21-45`, `:47-74` | 1 | the jar of the TUI, `dev-tui` with an example for each system |
| `README.md:16-23` | 11 | one line about `dropft` in "Key Features" |
| `README.md:26-30` | 11 | two clients on this machine: the command line and the terminal interface |
| `README.md:94-105` | 11 | what is said about the CLI (token, shared `conf/`, only on this machine) holds for `dropft` |
| `README.md:168-171` | 11 | `dropft` asks for secrets in masked fields; the known limitation covers both clients |
| `README.md:199-208` | 11 | the three `DROPFILE_TUI_*` variables |
| `README.md:210-212` | 11 | An open `dropft` counts as activity. It stops asking the daemon 20 minutes after the last key, so the idle time of the daemon starts then. |
| `README.md:226-229` | 11 | where `dropft` was tested, only what was really tested (stage 12 completes it) |
| `README.md:231-274` | 11 | `dropft` next to `dropf`: `PATH`, the second symbolic link, "Run `dropft` for the terminal interface" |
| `README.md:276-282` | 11 | both links; `termux-setup-storage`; the keys Esc, Tab, Ctrl and the arrows are in the extra row of the Termux keyboard |
| `README.md:378`, a new section before "Public Internet Routing" | 11 | "Terminal interface": what it is, smallest size 40x12, the keys (`components.md`, section 3), the list of actions behind Ctrl+G, marks, choosing a file, the QR code, how to copy a value with the selection of the terminal |
| `README.md:501-510` | 11 | `dropfile-tui.application.properties` in the table |
| `README.md:528-529` | 11 | the daemon, the CLI and `dropft` need the variable |
| `README.md:556-574` | 11 | the second wrapper |

Security statements stay as modest as they are: `dropft` adds no protection and no new way to reach the daemon.

## 12. Requirements

| # | Stage | Requirement | Check |
|---|---|---|---|
| B1 | 1 | `mvn clean verify` in the root builds `dropfile-tui` and runs its tests. From stage 2 the same holds for `dropfile-client`. | output of Maven |
| B2 | 1 | `mvn package` makes `dropfile-tui/target/dropfile-tui-<version>.jar`, the only `*.jar` there. It starts with `java -jar` from another folder without any other file, with and without `-Dspring.aot.enabled=true`. | by hand: copy it away, open the UI both ways |
| B3 | 1 | The jar holds the classes that `process-aot` generated, its manifest has `Implementation-Version` and `Enable-Native-Access: ALL-UNNAMED`, and it contains neither Lombok nor picocli. Starting the UI prints no warning of the JVM about native access. | by hand: `jar tf` shows `DropFileTuiApplication__ApplicationContextInitializer.class`; the manifest |
| B4 | 1 | All four release archives can be built after every stage that adds a module (1, 2) and after stage 11. | by hand: `release/release.portable.sh` and one of the others; the three others are equal |
| B5 | 1 | `development/dev-tui.sh` and `.cmd` start the TUI of the instance and port that `dev-cli` would use, and say what is missing without a jar. | by hand on Windows and Linux |
| B6 | 1 | Arguments, messages and exit codes are those of section 7, the ones about settings from stage 3. | `DropFileTuiApplicationTest` calls `start` with `--version`, `--help`, a wrong argument and two arguments; by hand for the rest |
| B7 | 2 | `docker/Dockerfile` builds after stage 2, and `dropf status` works in the container. | by hand |
| B8 | 3 | `application.properties` has the five keys of section 6 and no others, and `dropft` starts with it. | `DropFileTuiApplicationTest` compares the keys of the resource |
| B9 | 11 | Every archive holds `bin/dropft` (Windows: `bin/dropft.cmd`, portable: both), `jars/tui/dropfile-tui.jar` and `conf/dropfile-tui.application.properties`; the file without extension is executable. | by hand: `tar -tvzf` |
| B10 | 11 | The launchers pass heap, CPU count, folders, settings file and `-Dspring.aot.enabled=true` as in section 5, every variable of section 5.4 changes what it names, and the exit codes of section 7 reach the shell. They write no file, so `dropft` also starts from a folder without write permission. | by hand: `jcmd <pid> VM.command_line`; a read-only folder |
| B11 | 11 | The launchers work in a folder with spaces, with Japanese letters and, on Windows, with parentheses in its name, and through a symbolic link on Linux. | by hand |
| B12 | 11 | Ctrl+C and Ctrl+Q end a `dropft` that was started by `dropft.cmd` at once; `cmd` does not ask "Terminate batch job (Y/N)?". | by hand on Windows, in PowerShell and in `cmd` |
| B13 | 11 | After the install scripts both `dropf` and `dropft` start from `~/.local/bin`. | by hand on Linux and in Termux |
| B14 | 11 | `docker/dropfile-tui.docker.wrapper.sh` opens the TUI in the running container; the section `daemon` shows its data. | by hand |
| B15 | 11 | The license texts of TamboUI and JLine are in the jar. | by hand: `jar tf` |
| B16 | 1, 2, 3, 11 | The documents of section 11 are changed in their stages. | `docs-reviewer` through `/verify-spec` |

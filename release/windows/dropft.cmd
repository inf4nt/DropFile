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

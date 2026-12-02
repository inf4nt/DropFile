@echo off
setlocal

for %%I in ("%~dp0.") do set "SCRIPT_DIR=%%~fI"
for %%I in ("%SCRIPT_DIR%\..") do set "PROJECT_ROOT=%%~fI"

if not defined DROPFILE_DEV_INSTANCE set "DROPFILE_DEV_INSTANCE=dev2"
if not defined DROPFILE_DEV_PORT set "DROPFILE_DEV_PORT=18182"
if not defined DROPFILE_DEV_HOST set "DROPFILE_DEV_HOST=127.0.0.1"

powershell.exe -NoProfile -Command "if (($env:DROPFILE_DEV_INSTANCE -notmatch '^[A-Za-z0-9][A-Za-z0-9_-]*$') -or ($env:DROPFILE_DEV_PORT -notmatch '^[0-9]{1,5}$') -or ([int]$env:DROPFILE_DEV_PORT -lt 1) -or ([int]$env:DROPFILE_DEV_PORT -gt 65535)) { exit 1 }"
if errorlevel 1 (
    echo Invalid DROPFILE_DEV_INSTANCE or DROPFILE_DEV_PORT.
    exit /b 2
)

set "INSTANCE_CONF=%PROJECT_ROOT%\conf\%DROPFILE_DEV_INSTANCE%"
set "INSTANCE_SECRETS=%INSTANCE_CONF%\conf"
if not exist "%INSTANCE_SECRETS%" mkdir "%INSTANCE_SECRETS%"

set "JAR_PATH="
for %%J in ("%PROJECT_ROOT%\dropfile-cli\target\dropfile-cli-*.jar") do if exist "%%~fJ" (
    if defined JAR_PATH (
        echo Found multiple CLI jars. Build the project and remove stale jars.
        exit /b 1
    )
    set "JAR_PATH=%%~fJ"
)
if not defined JAR_PATH (
    echo No packaged CLI jar found in dropfile-cli\target. Build the project first.
    exit /b 1
)

java ^
    "-Ddropfile.daemon.daemon-secrets.directory=%INSTANCE_SECRETS%" ^
    "-Ddropfile.daemon.installation-seed.directory=%INSTANCE_SECRETS%" ^
    "-Ddropfile.daemon.host=%DROPFILE_DEV_HOST%" ^
    "-Ddropfile.daemon.port=%DROPFILE_DEV_PORT%" ^
    -jar "%JAR_PATH%" ^
    %*
exit /b %ERRORLEVEL%

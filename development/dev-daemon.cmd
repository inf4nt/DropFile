@echo off
setlocal

for %%I in ("%~dp0.") do set "SCRIPT_DIR=%%~fI"
for %%I in ("%SCRIPT_DIR%\..") do set "PROJECT_ROOT=%%~fI"

if not defined DROPFILE_DEV_INSTANCE set "DROPFILE_DEV_INSTANCE=dev2"
if not defined DROPFILE_DEV_PORT set "DROPFILE_DEV_PORT=18182"

powershell.exe -NoProfile -Command "if (($env:DROPFILE_DEV_INSTANCE -notmatch '^[A-Za-z0-9][A-Za-z0-9_-]*$') -or ($env:DROPFILE_DEV_PORT -notmatch '^[0-9]{1,5}$') -or ([int]$env:DROPFILE_DEV_PORT -lt 1) -or ([int]$env:DROPFILE_DEV_PORT -gt 65535)) { exit 1 }"
if errorlevel 1 (
    echo Invalid DROPFILE_DEV_INSTANCE or DROPFILE_DEV_PORT.
    exit /b 2
)

set "INSTANCE_HOME=%PROJECT_ROOT%\conf\%DROPFILE_DEV_INSTANCE%"
set "LOG_PATH=%INSTANCE_HOME%\logs"
if not exist "%INSTANCE_HOME%" mkdir "%INSTANCE_HOME%"
if not exist "%LOG_PATH%" mkdir "%LOG_PATH%"

set "JAR_PATH="
for %%J in ("%PROJECT_ROOT%\dropfile-daemon\target\dropfile-daemon-*.jar") do if exist "%%~fJ" (
    if defined JAR_PATH (
        echo Found multiple daemon jars. Build the project and remove stale jars.
        exit /b 1
    )
    set "JAR_PATH=%%~fJ"
)
if not defined JAR_PATH (
    echo No packaged daemon jar found in dropfile-daemon\target. Build the project first.
    exit /b 1
)

java ^
    "-Ddropfile.daemon.application-home.directory=%INSTANCE_HOME%" ^
    "-Dserver.port=%DROPFILE_DEV_PORT%" ^
    "-Dlogging.path=%LOG_PATH%" ^
    -jar "%JAR_PATH%" ^
    %*
exit /b %ERRORLEVEL%

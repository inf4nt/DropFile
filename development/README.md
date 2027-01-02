# Development daemon instances

Build the daemon, CLI and TUI jars from the repository root with `mvn package`.
The launch scripts find the packaged jars under each module's `target` directory
and expect exactly one matching jar per module.

The scripts default to instance `dev2` on port `18182`. Each daemon instance
uses `conf/<instance>` as its application home. Based on the daemon's
`application.properties`, its persistent configuration and secrets are stored
in `conf/<instance>/conf`, and downloads are stored in
`conf/<instance>/downloads`. Logs are written to
`conf/<instance>/logs`, alongside that instance's configuration. The CLI uses
the same instance's secrets and connects to the configured port.

The default daemon configuration in `dropfile-daemon/src/main/resources/application.properties`
uses port `18181` and stores its secrets and installation seed in the project
root `conf/` directory when launched from the project root (for example, from
IntelliJ IDEA). This keeps the IDE daemon separate from the script daemon's
default `conf/dev2/` data.

## TUI

`dev-tui.{sh,cmd}` starts the terminal interface with the same variables, secrets
and port as `dev-cli.{sh,cmd}`. It needs a real terminal: its input and output
cannot be redirected.

```sh
./development/dev-tui.sh
```

```powershell
.\development\dev-tui.cmd
```

## Linux/macOS

Start one daemon:

```sh
export DROPFILE_DEV_INSTANCE=script
./development/dev-daemon.sh
```

In another terminal, run CLI commands against it:

```sh
export DROPFILE_DEV_INSTANCE=script
./development/dev-cli.sh <command>
```

Start another daemon by choosing a different instance name and port, then set
those same values when invoking its CLI:

```sh
export DROPFILE_DEV_INSTANCE=second
export DROPFILE_DEV_PORT=18183
./development/dev-daemon.sh
./development/dev-cli.sh <command>
```

## Windows

The Windows scripts default to `dev2` on port `18182`. In **PowerShell**, set
environment variables with `$env:` (the `set "NAME=value"` syntax below is for
Command Prompt, not PowerShell). For example, to start the daemon as `dev3`:

```powershell
$env:DROPFILE_DEV_INSTANCE = "dev3"
$env:DROPFILE_DEV_PORT = "18183"
.\development\dev-daemon.cmd
```

In another PowerShell terminal, use the same instance and port for CLI commands:

```powershell
$env:DROPFILE_DEV_INSTANCE = "dev3"
$env:DROPFILE_DEV_PORT = "18183"
.\development\dev-cli.cmd status
```

In **Command Prompt** (`cmd.exe`), use `set`:

```cmd
set "DROPFILE_DEV_INSTANCE=dev3"
set "DROPFILE_DEV_PORT=18183"
development\dev-daemon.cmd
development\dev-cli.cmd status
```

For IntelliJ IDEA, launch the daemon from the project root with the default
configuration (port `18181`, data in root `conf/`). The script daemon's default
instance is `dev2` on port `18182`; override both variables using the syntax for
your shell when selecting another instance. For further script daemons, choose
a different instance name and port. `DROPFILE_DEV_HOST` can override the CLI's
default host (`127.0.0.1`). The daemon accepts `/api/*` only from a loopback address and answers
any other address with `404`, so use another host only to test that restriction.

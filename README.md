![CI Build](https://github.com/inf4nt/DropFile/actions/workflows/ci-cd.yml/badge.svg)

# DropFile

DropFile is a peer-to-peer file sharing tool made of a background daemon (`dropfd`) and a command-line client (`dropf`).
Two daemons talk to each other over plain HTTP. Instead of relying on HTTPS and certificates,
they establish trust with a one-time access key and then encrypt all peer traffic inside their own
application-layer tunnel (X25519 key agreement, HKDF-SHA256, ChaCha20-Poly1305).

> ⚠️ **Status of the security design**
>
> The tunnel is built from standard, well-studied primitives, but the protocol that combines them is DropFile's own
> and **has not been independently audited**. Treat it accordingly: it is designed to protect transfers on untrusted
> networks, but it does not carry the assurance of TLS or WireGuard. See [Security model and limitations](#security-model-and-limitations).

# Key Features
- **Encrypted peer tunnel:** every daemon-to-daemon operation is encrypted and authenticated with ChaCha20-Poly1305 (AEAD), with separate keys per direction.
- **No certificates to manage:** works over plain HTTP, so it can run on a LAN, behind a reverse proxy, or through a Cloudflare Tunnel without setting up a PKI.
- **Designed for forward secrecy (unaudited):** each session derives fresh keys from an ephemeral X25519 exchange. Session keys live only in memory.
- **Per-peer identities:** a separate RSA-2048 key pair is created for each pair of peers, so reconnecting after a restart needs no secret.
- **Quickshare:** share a file with any device (phone, TV, browser) through a short-lived link and QR code, optionally inside an AES-256 encrypted ZIP.
- **Terminal interface:** `dropft` does what the command line does, with menus and tables, also on a phone in Termux.
- **LAN discovery:** daemons announce themselves over multicast so you can find peers on the local network.
- **Small footprint:** the launchers default to 1 CPU and a 256 MB heap for the daemon, and the daemon shuts itself down after a period of inactivity.

# System Topology
- DropFile splits responsibilities between two clients on this machine, a command-line client (`CLI`, `dropf`) and a terminal interface (`dropft`), and a long-running network worker (`Daemon`).
- A client controls its own daemon through the control plane (`/api/*`). Daemons talk to each other through the peer plane (handshake and tunnel endpoints).
- Both planes are served on the same port (`18181` by default).

<img src="./assets/cli-daemon-tunnel-daemon.png" alt="Schema">

# Daemon-to-Daemon Cryptographic Tunnel
- **No HTTPS required:** payloads are encrypted at the application layer, so an observer on the network sees ciphertext
  plus some metadata (see [limitations](#security-model-and-limitations)).
- **Why ChaCha20-Poly1305?** It is a modern AEAD cipher that provides confidentiality and integrity in one pass and is fast in software.
- **Single tunnel endpoint:** all peer operations (listing shares, downloading chunks, ping, …) are commands sent through `POST /s/t`.
  The receiving daemon checks the session, decrypts the request, rejects replays, and dispatches the command by name.
- **Optional compression:** the requesting daemon can ask for the response to be gzip-compressed before it is encrypted
  (`dropfile.daemon.tunnel.client.compress.enabled`, on by default, compression level 1).
  This helps with compressible files such as text, logs, or uncompressed databases.

# Handshake Protocol & Trust Establishment

Before any file transfer, the two daemons establish trust and derive session keys. The peer plane exposes:

| Endpoint     | Purpose                                                   |
|--------------|-----------------------------------------------------------|
| `POST /s/h`  | First handshake, authenticated with a one-time access key |
| `POST /s/h/s`| Session renewal between already-trusted peers             |
| `POST /s/h/r`| Readiness check between already-trusted peers             |
| `POST /s/t`  | Encrypted tunnel                                          |
| `GET /s/qs/{id}` | Quickshare download (no handshake)                    |

#### Scenario A: First connection (one-time access key)
The receiving side generates an access key with `dropf connections access generate`. The key is single-use and expires after **10 minutes**.
The connecting side sends a request encrypted with a key derived from the access key, signed with its new RSA key, and carrying its ephemeral X25519 public key:

```java
public record HandshakeRequestDTO(String accessKeyId,
                                  byte[] payload,
                                  byte[] nonce,
                                  byte[] signature) {

    public record Payload(UUID requestId,
                          byte[] clientSalt,
                          byte[] publicKeyRSA,
                          byte[] publicKeyDH,
                          long timestamp) {
    }
}
```
The receiving side answers with its own RSA and X25519 public keys. Both sides then derive the tunnel keys
with HKDF-SHA256 from the X25519 shared secret, salted with both sides' random salts.
<img src="./assets/handshake.png" alt="Schema">

#### Scenario B: Reconnecting (no secret needed)
Once trust is established and the RSA keys are saved, the access key is no longer needed.
When a daemon restarts or a session expires, the peers run a signed handshake via `/s/h/s`: both sides sign their messages with the
per-peer RSA keys and exchange fresh X25519 keys, which gives new session keys.
<img src="./assets/session.png" alt="Schema">

# Cryptographic Lifecycle
- **Access key (bootstrap):** a random 60-bit key in the form `xxxx-xxxx-xxxx`. It is the only thing that authenticates the first connection,
  so it **must be passed over a secure out-of-band channel** (in person, a trusted messenger). DropFile assumes that channel is secure;
  if it is not, the protocol does not work. It is held only in memory, works once, and expires after 10 minutes.
- **Session keys (X25519):** derived during each handshake, kept only in RAM, and lost when either daemon stops.
- **RSA keys (long-term identity):** one RSA-2048 key pair per pair of peers (the keys for `A <-> B` differ from those for `A <-> C`).
  They are stored encrypted in `conf/.trustin.bin` (peers that connected to you) and `conf/.trustout.bin` (peers you connected to).
- **Node identity (RSA):** each node also has one persistent RSA-2048 key pair, created on the first start and stored encrypted in `conf/.node.identity.bin`.
  It gives the node its fingerprint, signs the node keys in the handshake response, and signs LAN discovery announcements.
- **Replay protection:** handshake and tunnel requests carry a request id and timestamp. Requests older than 30 seconds,
  too far in the future, or already seen are rejected.

# CLI-to-Daemon Control Plane
What this section says about the CLI holds for the terminal interface `dropft` too.

- **Daemon token:** the management API (`/api/*`) requires a Bearer token. The daemon generates a new token on every start
  and writes it, encrypted, to `conf/.daemon.bin`. Requests without a valid token get `404`.
- **Automatic CLI authentication:** the CLI reads and decrypts `conf/.daemon.bin` and adds the token to its requests, so no login is needed.
  This is why the CLI and the daemon must share the same `conf/` directory.
- **Network exposure:** the daemon listens on **all network interfaces** by default, because peers must reach the peer plane (`/s/*`) on the same port.
  `/api/*` is different: the daemon accepts it only from a loopback address (`127.0.0.1` or `::1`) and answers requests from any other address with `404`,
  even when the token is valid. The check is built in and cannot be configured. It uses the address of the connection, and the daemon sets
  `server.forward-headers-strategy=none` so that `X-Forwarded-For` cannot change it; do not enable forwarded headers in `conf/`. The CLI connects to `127.0.0.1`, so the token never leaves the host.
- **No remote CLI:** the CLI must run on the same machine as the daemon (in Docker, in the same container).
- **Tunnels and proxies:** a Cloudflare Tunnel or reverse proxy on the same machine reaches the daemon from `localhost`, so it passes the address check.
  If it forwards the whole port, `/api/*` becomes reachable through it, protected only by the token.

<img src="./assets/cli-daemon.png" alt="Schema">

# Security model and limitations

What DropFile is designed to protect against:
- Passive eavesdropping on peer traffic (file contents and commands are encrypted).
- Tampering with peer traffic (AEAD authentication, signed handshakes).
- Replaying captured requests.
- Reading past sessions after a long-term key leaks (by design, since session keys are ephemeral; not audited).

What it does **not** protect against, or protects only partly:
- **Unaudited protocol:** the protocol has not been reviewed by a third party. Bugs in the design or implementation are possible.
- **Metadata:** an observer can see IP addresses, endpoint paths, the access-key id, peer fingerprints, timing, and approximate transfer sizes.
- **An insecure channel for the access key:** the access key must be passed out of band over a channel you trust. DropFile does not defend against
  a leaked or intercepted key: whoever gets it within its 10-minute lifetime can pair with your daemon, and someone who holds it and sits on the network path
  can impersonate the other side. This is a trust assumption of the protocol, not something the handshake can compensate for.
  The access-key id sent in the first request is the SHA-256 hash of the key, so share keys only through a trusted channel and use them promptly.
- **Local access to the `conf/` directory:** the `.bin` files in `conf/` are encrypted with a key derived from `conf/.installation.json`,
  which is stored in the same directory. This prevents casual reading but is **not** protection against someone who can read the folder.
  It is **obfuscation more than security**. Close the folder with the means of your operating system; see "Machines shared with other users" below
  and "Unrestricted `conf/`" under "Accepted by design".
- **Quickshare without `--secure`:** files shared with `--secure false` travel as plain HTTP.
- **Denial of service:** the daemon is built to run on one CPU and 256 MB, and its rate limiter is a fuse for that, not a defense against an attacker.
  It is a set of global semaphores (4 for handshake requests, 20 for the tunnel, 20 for quickshare downloads; `dropfile.daemon.server.servlet.rate-request.*`).
  Every request takes a permit, including invalid and unauthenticated ones, and a request that stalls holds its permit until it ends (up to 30 seconds for handshake and tunnel requests, up to 24 hours for quickshare downloads).
  Anyone who can reach the port can hold all permits, so pairing, tunnel requests or quickshare downloads get `429`, or all connections (`server.tomcat.max-connections`, 80 by default), and then the local CLI cannot connect either.
  If you expose the port to the internet, put a reverse proxy, a firewall or Cloudflare with rate-limiting and WAF rules in front of it.
  A "verify you are human" challenge does not work here, because daemons and `curl` clients cannot pass it.

Accepted by design (these follow from the trust model and are not treated as vulnerabilities):
- **Relaying a handshake.** A malicious peer can forward another node's handshake response. The relay learns no tunnel keys and cannot read or change the traffic.
- **Addresses in LAN discovery announcements.** The announcement is signed by a peer you already trust, and the address is only a hint:
  the daemon uses it after a signed readiness check. A trusted peer can make your daemon send that readiness request to any address on your LAN,
  with a fixed path and body and without seeing the result.
- **Unrestricted `conf/` and a copyable installation.** `conf/` and its files get the default permissions of the process (the umask on Linux and macOS,
  the inherited ACL on Windows), and the key that decrypts the `.bin` files comes from `conf/.installation.json` in the same directory.
  Whoever can read the folder, or gets a copy of it, has a working installation: the node identity, the trust relations and the daemon token come with it.
  This is a deliberate choice:
  - **Simplicity.** There is no password and nothing to set up: copy the folder and run. This is the main goal of the project.
  - **Threat model.** DropFile exchanges files; it is not a store for high-value secrets such as wallet keys. Someone who has access to your operating system as you, or as root,
    can already read the files you would share, so the daemon gives them nothing new. Malware or root on the machine is out of scope.
  - **Cost.** A real fix needs platform-specific code (several implementations behind an interface), a fallback for systems without a secret store (Termux, Docker, a server without a desktop session)
    and a way to move an installation to another machine. That is more code and more modes to maintain than the threat justifies.
  - **How it could be fixed.** Keep the seed (the UUID the key is derived from) in the secret store of the operating system instead of `.installation.json`:
    Credential Manager (DPAPI) on Windows, Keychain on macOS, Secret Service (libsecret) on Linux. A copied folder would then be useless on another machine.
    On Linux and macOS, `0600` on the files and `0700` on `conf/` would also keep other users out, but they do not help against a copied folder and do not exist on Windows.
  - **Classification.** CWE-276 (Incorrect Default Permissions). By a rough CVSS 3.1 estimate (`AV:L/AC:L/PR:L/UI:N/S:U/C:H/I:L/A:N`) it is about 6.1 in the worst case,
    a multi-user machine with a readable folder; on a personal computer, a phone or Docker the real risk is close to zero. This is the maintainer's estimate, not an official score.

## Machines shared with other users

DropFile aims to be usable on a machine where other people have accounts, as far as that is possible.

**Why you should close the DropFile folder.** What protects the files in `conf/` is obfuscation more than security: they are encrypted, but the key is derived from a file that lies
next to them. This is deliberate, so that a copied folder simply runs, with no password and nothing to set up. The consequence is that whoever can read the folder has your installation:
they can control your daemon and use your node identity and trust relations, so they can act as you towards the peers you are paired with.
DropFile does not restrict the permissions of the folder itself, so the operating system has to:
- On Linux and macOS: `chmod 700 /path/to/dropfile`, so that no other user can enter it.
- On Windows: keep it inside your user profile, which other accounts cannot read by default.

Also on a shared machine:
- **Do not write secrets on the command line.** Other users can see the arguments of your processes. Use `--secret` without a value, and the program asks for the access key
  or the quickshare password; the `connect` commands printed by `dropf connections access generate` already have this form.
- **Known limitation:** the CLI and `dropft` do not check that the process answering on the daemon's port is your daemon. While your daemon is stopped, another user can listen on that port
  and receive what they send. `dropft` asks for the access key and the quickshare password in masked fields.

Root, and anything that runs under your own account, is out of scope.

# Technical Specifications

| Parameter            | Standard / Technology                                                                 |
|----------------------|---------------------------------------------------------------------------------------|
| Symmetric encryption | ChaCha20-Poly1305 (AEAD), random 96-bit nonces                                        |
| Key derivation       | HKDF-SHA256 (RFC 5869), separate client→server and server→client keys                  |
| Key agreement        | X25519 (ephemeral, per session)                                                       |
| Identity             | RSA-2048 with SHA256withRSA signatures (one key pair per pair of peers, persistent)    |
| Access key           | 12 Crockford base32 characters (60 bits), single use, 10-minute lifetime               |
| Quickshare archive   | ZIP with AES-256 encryption (zip4j)                                                   |
| Local files          | `conf/.trustin.bin`, `conf/.trustout.bin` (peer trust), `conf/.daemon.bin` (token), `conf/.node.identity.bin` (node keys), encrypted with ChaCha20-Poly1305 |
| Control plane auth   | Bearer token, regenerated on every daemon start; accepted only from a loopback address |

# Performance

The author measured the following throughput over the loopback interface (`127.0.0.1`).
Treat these numbers as indicative only. They depend heavily on hardware, file type, and compression.

* **Default launcher settings (1 CPU, 256 MB heap):** about **120 MB/s**.
* **More CPU and memory:** up to about **700 MB/s** on capable hardware.

On a real LAN or the internet, network bandwidth and latency are usually the bottleneck, so the default settings are enough for most uses.
The daemon's resources can be changed with environment variables read by the launchers:

| Variable                     | Default | Applies to |
|------------------------------|---------|------------|
| `DROPFILE_DAEMON_CPU_COUNT`  | `1`     | daemon     |
| `DROPFILE_DAEMON_RAM_MB_XMX` | `256`   | daemon     |
| `DROPFILE_DAEMON_RAM_MB_XMS` | `64`    | daemon     |
| `DROPFILE_CLI_CPU_COUNT`     | `1`     | CLI        |
| `DROPFILE_CLI_RAM_MB_XMX`    | `128`   | CLI        |
| `DROPFILE_CLI_RAM_MB_XMS`    | `64`    | CLI        |
| `DROPFILE_CLI_CDS_ENABLED`   | `true` (`false` in the portable build) | CLI |
| `DROPFILE_TUI_CPU_COUNT`     | `1`     | terminal interface |
| `DROPFILE_TUI_RAM_MB_XMX`    | `128`   | terminal interface |
| `DROPFILE_TUI_RAM_MB_XMS`    | `64`    | terminal interface |
| `DROPFILE_DAEMON_APPLICATION_HOME_DIRECTORY` | the installation directory | daemon |

**Idle shutdown:** when the daemon has had no activity for 30 minutes, it shuts itself down.
Change this with `dropfile.daemon.idle.shutdown-timeout` (`0` disables it). In-memory state, such as session keys,
access keys, and quickshare links, is lost when the daemon stops.
An open `dropft` counts as activity. It stops asking the daemon 20 minutes after the last key, so the idle time of the daemon starts then.

# Installation

Prebuilt archives are published on the [`nightly` release](https://github.com/inf4nt/DropFile/releases/tag/nightly):

| Archive                         | Contents                                         |
|---------------------------------|--------------------------------------------------|
| `dropfile-windows-x64.tar.gz`   | Application with a bundled Java runtime          |
| `dropfile-linux-x64.tar.gz`     | Application with a bundled Java runtime          |
| `dropfile-macos-x64.tar.gz`     | Application with a bundled Java runtime          |
| `dropfile-portable.tar.gz`      | Application only, requires Java 25 or newer      |

Each archive unpacks into a `dropfile/` folder with `bin/`, `conf/`, `downloads/`, `jars/`, `logs/` and, except for the portable build, `runtime/`. The portable build has `installer/` instead of `runtime/`.

# Support
The application runs on any platform with Java 25 or newer.
Tested on: Windows 10/11 x64, WSL2, Debian x64, macOS x64, Termux (Android).
The terminal interface `dropft` was tested in Linux containers, under tmux; it has not been tried yet on the other platforms.

##### Windows
1. Unpack the archive, for example to `C:\dropfile` (`tar -xzf dropfile-windows-x64.tar.gz`).
2. Add `C:\dropfile\bin` (the `bin` folder of the unpacked archive) to `PATH`. The launchers find their installation from their own location, so no other variable is needed.
3. Open a new terminal and run `dropf`, or `dropft` for the terminal interface.

##### Linux/macOS
1. Unpack the archive into your home directory:
```
$ tar -xzf dropfile-linux-x64.tar.gz -C $HOME
```
2. Make `dropf` available in one of these ways. The files in `bin/` may need execute permission (`chmod +x`).
```
#1 PATH entry
export PATH=$PATH:$HOME/dropfile/bin
```
```
#2 Symlink
$ ln -sf "$HOME/dropfile/bin/dropf" "$HOME/.local/bin/dropf"
$ ln -sf "$HOME/dropfile/bin/dropft" "$HOME/.local/bin/dropft"
```
```
#3 Direct execution
$ ~/dropfile/bin/dropf
```
3. Run `dropf`. Without arguments it prints system information, the CLI configuration, and the list of commands:
```
Usage: dropf [-hVy] [--ignore-error] [--list] [--live] [--stacktrace] [--table]
             [COMMAND]
  -h, --help           Show this help message and exit.
      --ignore-error   Continue --live polling even if the command encounters
                         an error
      --list           Print result as a list
      --live           Run this command in live update mode
      --stacktrace     Show detailed information about error
      --table          Print result as a table
  -V, --version        Print version information and exit.
  -y                   Auto confirmation
Commands:
  connections, c  Connections commands
  daemon, d       Daemon commands
  quickshare, q   Quickshare commands
  status          Daemon status
  start           Daemon start
  shutdown        Daemon shutdown
```
Run `dropft` for the terminal interface.

# Termux (Android)
Termux uses the portable build and needs Java 25 or newer. In the unpacked portable archive:
1. Run `./installer/termux/full-install.sh` to install Java 25 and set up the `dropf` and `dropft` commands.
2. Or run `./installer/termux/nano-install.sh` if Java 25 is already installed.

Both scripts create `dropf` and `dropft` symlinks in `~/.local/bin`. On regular Linux with Java already installed,
use `./installer/linux/nano-install.sh`.

To choose files of the phone in `dropft`, run `termux-setup-storage` once. Esc, Tab, Ctrl and the arrows are in the extra row of the Termux keyboard.

# Examples
Start the daemon first:
```
$ dropf daemon start
$ dropf daemon status
```
`dropf start`, `dropf status` and `dropf shutdown` are shortcuts for the same commands.

#### Daemon commands
```
Usage: dropf daemon [-h] [COMMAND]
Daemon commands
  -h, --help   Show this help message and exit.
Commands:
  shutdown     Daemon shutdown
  status       Daemon status
  start        Daemon start
  cache-reset  Daemon cache reset
  gc           Triggers internal garbage collection and cleanup of stale state
```

#### Connections
```
Usage: dropf connections [-h] [COMMAND]
Connections commands
  -h, --help   Show this help message and exit.
Commands:
  connect, c           Perform connection to the given address
  current              Retrieve current connection
  trusted-in, in, i    Retrieve trusted-in connections
  trusted-out, out, o  Retrieve trusted-out connections
  disconnect           Disconnect trusted-out connection
  revoke               Drop trusted-in connection
  access, a            Access keys command
  reconnect            Reconnect to the current fingerprint connection or a
                         specified fingerprint
  browse, b            Browse operations
  discovery            Discovery peers commands
  share, s             Share commands
  download, d          Download commands
  traffic              Retrieve connection traffic
  ping                 Perform ping to the current connection
```

#### Connecting two daemons
On the machine you want to connect **to**, generate an access key. The output also lists ready-to-run `connect` commands for the machine's addresses:
```
$ dropf connections access generate

{
  "id" : "3f9c1e…",
  "key" : "k7m2-9xqa-4h1d",
  "ttlMillis" : 600000,
  "expiredAt" : "2026-03-29 10:49:29",
  "commands" : [ "dropf connections connect 192.168.1.5:18181 --secret" ],
  "created" : "2026-03-29 10:39:29"
}
```
On the other machine, run one of those commands within 10 minutes. It asks for the key: enter the value of `key`.
```
$ dropf connections connect 192.168.1.5:18181 --secret
Access key: k7m2-9xqa-4h1d
```
The command has no key in it on purpose: a key written on the command line can be read by other users of the same machine (in the process list) and stays in the shell history.
`--secret <access-key>` is still accepted, for scripts.
Later connections to a trusted peer need no key:
```
$ dropf connections connect 192.168.1.5:18181 --fingerprint <fingerprint>
$ dropf connections reconnect
```
Peers on the same LAN can be listed with `dropf connections discovery ls`.

#### Sharing and downloading
On the sharing side, add a file. On the connected side, browse the peer's files and download one:
```
$ dropf connections share add /home/user/report.pdf
$ dropf connections browse ls
$ dropf connections browse get <file-id>
$ dropf connections download ls
```
Downloaded files are saved to `dropfile/downloads/`.

#### Stopping a download and removing its file
A download cannot be resumed, so a stopped download has no use. `kill` and `kill-all` stop a download **and remove its file**:
```
$ dropf connections download kill <operation-id>
$ dropf connections download kill-all
```
- **Cancel a running download:** `kill <operation-id>` stops it and removes the partial data. Operation ids come from `download ls` and may be given as a prefix.
- **Clear the history:** `kill` and `kill-all` are the only way to remove entries from the download history. They remove the entry and delete the file at its destination path, **even when the download has already completed**. To keep a downloaded file, do not kill its operation.
- **Clear everything:** `kill-all` stops every running download and deletes the files of all history entries, completed ones included. There is no trash.

`kill` deletes whatever is at the operation's destination path. If you deleted a downloaded file and later put another file with the same name there, `kill` of the old operation removes the new file.

# Terminal interface

`dropft` is a terminal interface for the daemon on the same machine. It does what the `dropf` commands do: connections, shared files, downloads, quickshare links and the daemon itself.
It needs a terminal of at least 40x12 characters, so it also works on a phone held upright, with the keyboard open.
If the daemon is not running, `dropft` offers to start it.

| Key | What it does |
|---|---|
| arrows, PgUp, PgDn, Home, End | move |
| Enter | open, or answer with the focused button |
| Esc | back; on the menu, quit |
| Tab, Shift+Tab | next and previous field, button or link |
| Space | mark a row, or change a field |
| Ctrl+N | add, connect, generate or download, depending on the screen |
| Ctrl+D, Delete | remove, disconnect, revoke or kill |
| Ctrl+X | the same for all rows |
| Ctrl+E, Ctrl+Y | reconnect, ping |
| Ctrl+T | mark all visible rows |
| Ctrl+F, Ctrl+O, Ctrl+L | filter, sort, download status |
| Ctrl+R | refresh |
| Ctrl+U, Backspace | in the file chooser: hidden files, parent folder |
| Ctrl+G | list of everything that can be done on this screen |
| Ctrl+Q, Ctrl+C | quit |

The last line of the screen shows the keys that work right now; Ctrl+G lists them all, which helps on a narrow screen or when the terminal takes a key for itself.

- **Marks:** actions work on the marked rows, or on the row under the cursor if none is marked.
- **Choosing a file:** adding a share or a quickshare link opens a file chooser. Enter opens a folder or picks a file; typing filters the list, and a path can be typed or pasted.
- **QR code:** the details of a quickshare link and of an access key show it when the window is large enough (about 40x40 characters); otherwise a note says how much room it needs.
- **Copying:** long values are shown whole. Select them with the selection of your terminal.
# 🌐 Public Internet Routing (Cloudflare Tunnel)

Two daemons behind NAT or firewalls usually cannot reach each other directly. Instead of forwarding ports on your router,
you can expose your daemon through a free **Cloudflare Tunnel (cloudflared)**.
<img src="./assets/daemon-public-tunnel-daemon.png" alt="Schema">

**What Cloudflare can and cannot see:** peer traffic is encrypted by DropFile before it leaves your machine, so Cloudflare cannot
read file contents or commands. It can see metadata such as endpoint paths, timing, and sizes.
Quickshare downloads are different: they do not use the tunnel. With `--secure true` the file is an AES-256 encrypted ZIP;
with `--secure false` Cloudflare can read the file.

#### How to set it up
1. Start a Cloudflare Tunnel that points to your daemon's port (by default `18181`):
```
$ cloudflared tunnel --url http://localhost:18181
```
Cloudflare prints a public address, for example `https://your-custom-tunnel.trycloudflare.com`.

2. Tell DropFile its public address so access-key commands and quickshare links use it. Edit
`dropfile/conf/dropfile-daemon.application.properties`:
```
dropfile.daemon.external-host=https://your-custom-tunnel.trycloudflare.com
```
3. Restart the daemon (`dropf shutdown`, then `dropf start`).

From now on, `dropf connections access generate` and `dropf quickshare add` include links based on the external address.

# 📱 Quickshare (Ad-Hoc File Sharing)

Quickshare shares a file or folder with any device through a download link, without a handshake or a DropFile installation on the receiving side.
It is useful for sending a photo to your phone, a PDF to a colleague on the same Wi-Fi, or grabbing a log file from a server.

When you add a file, the daemon creates a temporary link (`/s/qs/{id}`), and the CLI prints a QR code in the terminal.

```text
  [ Host Machine ]                                       [ Receiver Device ]
  ┌────────────────────────┐                             ┌─────────────────┐
  │  dropf quickshare add  │                             │  Camera App     │
  │   (creates temporary   │ ─── Renders QR Code ──────> │  (Scans QR)     │
  │    download link)      │                             └────────┬────────┘
  └───────────┬────────────┘                                      │
              │                                                   ▼
              └═══════════════ Downloads secure-XXX.zip ══════════╝
                              (Opened with the shown password)
```

Defaults:
- **Encrypted archive:** the file is streamed as `secure-<id>.zip`, an AES-256 encrypted ZIP that contains an inner ZIP with your file.
  The archive is built on the fly, so no temporary file is written to disk.
- **Generated password:** a random 16-character password is shown next to the QR code.
- **Single use:** the link stops working as soon as a download starts. The daemon cannot tell a person from a program, so anything that opens the link first uses it up:
  a link preview in a messenger or e-mail client, a link scanner, an antivirus or a browser prefetch (a `HEAD` request counts too). The recipient then gets `404`.
  If you send the link through such a channel, create a multi-use link (`--single-use false`) or send the link to the recipient in a way that does not open it.
  With `--secure false` such a program also receives the file; with the default `--secure true` it receives only the encrypted archive.
- **Short lifetime:** every link, single-use or not, expires **10 minutes** after it is created. Links are kept in memory, so they also disappear when the daemon stops.
  The lifetime is the lifetime of the link, not of a download: the 10 minutes decide only whether a download can *start*, and a download that has started runs to the end.
- **A started download cannot be stopped:** `dropf quickshare rm` and `rm-all` remove the link, so nobody can start a new download with it,
  but downloads that are already running are not interrupted. To stop them, stop the daemon (`dropf shutdown`).

Keep in mind that the link itself travels over plain HTTP unless you use HTTPS (for example through a Cloudflare Tunnel).
The ZIP password protects the contents; it should be sent through a different channel than the link.

#### Default secure share
```
$ dropf quickshare add C:\cat_photo.jpg
```
```
{
    "id" : "f3k9x2m7q1ab",
    "resourcePath" : "C:\\cat_photo.jpg",
    "resourceRealPath" : "C:\\cat_photo.jpg",
    "size" : "715B",
    "secret" : "i7vVW3_4kB5R03Ge",
    "relative" : "/s/qs/f3k9x2m7q1ab",
    "external" : null,
    "wireless" : [ "http://192.168.1.10:18181/s/qs/f3k9x2m7q1ab" ],
    "ethernet" : [ ],
    "directory" : false,
    "secure" : true,
    "singleUse" : true,
    "expired" : false,
    "ttlMillis" : 600000,
    "expiredAt" : "2026-01-01 01:44:19",
    "updated" : "2026-01-01 01:34:19",
    "created" : "2026-01-01 01:34:19"
}

Connection type WIRELESS
Scan this QR code to download: URL http://192.168.1.10:18181/s/qs/f3k9x2m7q1ab
```
<img src="./assets/qrcode_to_google.png"  width="400" alt="Schema">

#### Raw transfer (no encryption)
For non-sensitive files, or for devices that cannot open encrypted ZIP files (some smart TVs or embedded devices):
```
$ dropf quickshare add C:\cat_photo.jpg --secure false
```
The file is served as is over HTTP, with no password. Compressible files are sent gzip-compressed (`Content-Encoding: gzip`), and folders are sent as a regular ZIP.

#### Multi-use link
To let several people or devices download the same file:
```
$ dropf quickshare add C:\cat_photo.jpg --single-use false
```
The link can be used any number of times until it expires (10 minutes) or you remove it with `dropf quickshare rm <id>`. Both only stop new downloads; a download that has already started is not interrupted.

#### Custom password
```
$ dropf quickshare add C:\cat_photo.jpg --secret my-passphrase
```
The archive is encrypted with your password instead of a generated one. Choose a long passphrase: ZIP passwords can be attacked offline once someone has the file.

Leave out the value (`--secret` alone) to be asked for the password, so it does not appear in the process list or in the shell history.

Other commands: `dropf quickshare ls`, `dropf quickshare show <id> --qrcode`, `dropf quickshare rm-all`.

# 💾 Backup and Recovery

DropFile is portable and self-contained. It does not install system services or registry keys, and everything lives in the `dropfile/` folder.

* **Back up:** copy the whole `dropfile/` folder (it contains `conf/`, `bin/`, `downloads/`, and so on).
* **Restore:** copy the folder to any machine and run it. Your trusted peers and settings are kept.

#### What is in `conf/`

| File                                    | Contents                                         | Encrypted |
|-----------------------------------------|--------------------------------------------------|-----------|
| `.installation.json`                    | Installation seed used to derive the file key    | No        |
| `.daemon.bin`                           | Daemon token                                     | Yes       |
| `.node.identity.bin`                    | Node keys                                        | Yes       |
| `.trustin.bin`, `.trustout.bin`         | Keys of trusted peers                            | Yes       |
| `share.entries.json`, `download.entries.json` | Shared files and download history          | No        |
| `dropfile-daemon.application.properties`, `dropfile-cli.application.properties`, `dropfile-tui.application.properties` | Configuration | No |

The plain JSON files (`share.entries.json`, `download.entries.json`) can be edited by hand, but only while the daemon is stopped, and at your own risk.
A running daemon keeps their content in memory and overwrites the file on its next change, so an edit made while it runs is lost.
A file that is not valid JSON, or that has fields the daemon does not know, makes the store fail.

The encrypted files can only be read together with `.installation.json`. That also means **a backup of `conf/` contains everything
needed to impersonate your daemon to its peers**, so store backups as carefully as you would store a private key.

#### Keeping the seed outside the folder

`.installation.json` can be kept in another directory, so that a copy of the DropFile folder alone cannot decrypt the `.bin` files. This does not help against someone
who can also read that directory, and the folder is no longer enough to restore the installation: back up the seed too.

1. Stop the daemon: `dropf shutdown`, and back up the whole `dropfile/` folder. This backup still contains the seed, so it can decrypt itself: keep it in a safe
   place, or delete it once the daemon runs with the moved seed.
2. Move `conf/.installation.json` to a directory of its own. The daemon does not share anything inside the seed directory or any folder that contains it, so a seed
   kept directly in your home directory would block sharing from the whole home directory.
3. Set `DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY` to that directory permanently for your account (`setx` on Windows, your shell profile on Linux and macOS),
   then open a new terminal. The daemon, the CLI and `dropft` need it.

If the daemon is started without the variable, it creates a new seed in `conf/` and then fails to start, because that seed cannot decrypt the existing files.
The log in `logs/` says `Cannot decrypt` and names the file; `dropf daemon start` itself does not print it. Delete the new `conf/.installation.json`, set the variable and
start again. **Never copy the new file over your own seed:** the encrypted files could not be read any more.

The same happens if the variable points to the wrong directory, for example because of a typo. The new seed is then created in that directory, not in `conf/`:
check the path, delete the `.installation.json` that appeared there, correct the variable and start again.

# Building from source

Building requires Java 25 and Maven:
```
$ mvn clean verify
```

#### Release archives (Docker)
The release scripts build the archives inside Docker, so nothing except Docker is needed on the host.
The archives are written to the `release/` directory.

| Target   | Script                                                                       | Output                         |
|----------|------------------------------------------------------------------------------|--------------------------------|
| Windows  | `release/release.windows.x64.bat` (or `release/release.windows.x64.sh`)       | `dropfile-windows-x64.tar.gz`  |
| Linux    | `release/release.linux.x64.sh`                                               | `dropfile-linux-x64.tar.gz`    |
| macOS    | `release/release.macos.x64.sh`                                               | `dropfile-macos-x64.tar.gz`    |
| Portable | `release/release.portable.sh`                                                | `dropfile-portable.tar.gz`     |

#### Running the daemon in Docker
> **Experimental.** The Docker setup works, but it is an experiment, not the intended way to use DropFile.
> The primary use case is unpacking a release archive and running `dropf` from it, much like unpacking Maven. See [Installation](#installation).

`docker/build.run.sh` builds and starts one container named `dropfile` with Docker Compose. The daemon is its main process
and listens on port `28282`; the CLI is in the same container. It asks whether to mount a shared folder
(`~/dropfile-daemon-share-mount`) so the containerized daemon can share files from the host. `docker/down.sh` stops it (it uses the default `docker-compose.yaml`).

Run CLI commands with the wrapper script, which calls `docker exec` in the container:
```
$ docker/dropfile-cli.docker.wrapper.sh status
```
The terminal interface runs the same way:
```
$ docker/dropfile-tui.docker.wrapper.sh
```
The CLI reaches the daemon over `127.0.0.1` inside the container, so `/api/*` works there. Requests that arrive through the published
port `28282` come from the Docker network, not from loopback, so the daemon rejects them. Peers and quickshare downloads use that port as before.
`dropf shutdown` stops the daemon and the container with it.

In the container, `.daemon.bin`, `.node.identity.bin` and `.installation.json` are stored in `/daemon-conf` (a named volume). The trust and share stores (`.trustin.bin`, `.trustout.bin`, `share.entries.json`, `download.entries.json`) are stored in `/app/conf` and are lost when the container is removed with `docker/down.sh` or rebuilt. The `docker-compose.yaml` variant sets `DROPFILE_DAEMON_EXTERNAL-HOST` to `host.docker.internal:28282`.

For local development with several daemon instances, see [`development/README.md`](development/README.md).

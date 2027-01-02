# Spec: DropFile desktop, build and release

Status: planned (2026-12-31). Implemented through stage: 0 of 9. Requirements, files and names of a later stage are not in the repository yet.

The project `desktop/`, its commands and tests, the packages for Windows and Linux, the settings of the Java runtime, the release scripts, CI and the documents that change. Stage tags and marks are explained in
[`README.md`](README.md).

## Context

- **F20.** The repository is a Maven build with four modules. The release Dockerfiles copy every `pom.xml` by name, so a new Maven module would break them until each is changed.
- **F21.** A release archive is a finished folder: `runtime/` with a Temurin JRE, `jars/daemon/dropfile-daemon.jar`, `jars/cli/dropfile-cli.jar`, `bin/`, `conf/`. The scripts in `release/` build it completely inside Docker, also for Windows.
- **F22.** CI runs `mvn clean verify` on every pull request. A push also runs all release scripts and replaces the files of the `nightly` release on GitHub.
- **F23.** The launchers of the archives start the daemon with one processor and 256 MB, and the CLI with a class data archive (CDS) that is made at the first run inside the program folder.

## Decisions

### D21. Where the project lives

| Option | For | Against |
|---|---|---|
| **`desktop/`, an npm project beside the Maven modules** | `mvn clean verify`, the poms and the existing Dockerfiles stay as they are; someone who works on the daemon needs no Node.js | Two build tools in one repository |
| A Maven module that runs npm through a plugin | One command builds everything | F20; every Maven build downloads Node.js and hundreds of packages |
| A repository of its own | Clean separation | A change of an endpoint and of its user interface would be two pull requests in two places |

### D22. Packaging tool

| Option | For | Against |
|---|---|---|
| **electron-builder** | NSIS installer, deb and tar.gz from one file; makes the Windows installer on Linux with Wine **[P]**; puts a folder of our own next to the application; writes the AppArmor profile that Ubuntu needs | 269 packages in the lock file; downloads NSIS and fpm during the build |
| Electron Forge | Maintained by the Electron project | For Windows it has makers for Squirrel, WiX, AppX and MSIX, none for NSIS **[D]**; Squirrel always installs into `%LocalAppData%\<name>` **[D]**, which leaves a user whose name the Java runtime cannot handle without a way out (`architecture.md`, "Start failures", code `java`) |
| `@electron/packager` and scripts of our own | Fewest dependencies | Installer, desktop file, icons and AppArmor profile by hand |

### D23. Package for Windows

**Chosen: an NSIS installer with pages** (`oneClick: false`), one `.exe`. The user chooses between "only for me", which needs no administrator, and "for all users", and can change the folder. The choice is needed: the Java runtime does not start from a folder
whose path has characters outside the ANSI code page, and the default folder for one user contains the user name (`architecture.md`, "Start failures"). A one-click installer has no such way out, a zip has no Start menu entry, and an MSI needs a second tool chain.

### D24. Packages for Linux

| Option | For | Against |
|---|---|---|
| **deb** | Dependencies, menu entry, icons, `dropf` in `/usr/bin`, AppArmor profile for the sandbox | Debian, Ubuntu and relatives only |
| **tar.gz** | Works without a package manager, for all others | No menu entry; the sandbox may need one manual step (B25) |
| AppImage | One file for all distributions | Its start script adds `--no-sandbox` without a word when user namespaces are not allowed, as on Ubuntu 24.04 and later **[P]**. That breaks the security requirements, and A11 would make the application refuse to start |
| Flatpak, Snap | Stores, updates | A sandbox around an application that shares any file the user picks and runs a server; not tried |
| rpm | Fedora and relatives | Possible with the same tool; there is nobody to test it |

### D25. Where the jars and the Java runtime come from

| Option | For | Against |
|---|---|---|
| **The finished archive `release/dropfile-<target>-x64.tar.gz`** | The same jars and runtime as in the archive release; no second Maven build | The archive has to be built first (B41 does it) |
| Build them again in the desktop Dockerfile | Independent | The Maven build and all its tests once more for each target |
| A smaller runtime with `jlink` | Smaller package; the runtime is 188 of 559 MB | The list of modules is kept by hand, and a missing one shows only when a user hits it. Not measured |

### D26. Java settings of the daemon

**Chosen: two processors, serial collector, 256 MB.** With one processor, the download of a quickshare folder keeps the daemon so busy that every other request waits: in a test all calls of `ping` and `shutdown` timed out until it ended (`BACKLOG.md`, item 15).
With two, the slowest `ping` took 81 ms **[P]**. The serial collector is named because Java would otherwise take a collector with more threads and memory on a machine with two processors and 2 GB. 256 MB is the value of the archives.

### D27. No class data archive

| Measured on Windows 11 | Without | With CDS |
|---|---|---|
| Daemon ready after its start | 2.2 s | about 1.2 s |
| Extra space | none | 54 MB for the daemon |
| Extra time once | none | 16 s |

**Chosen: none, for the daemon and for the bundled `dropf`.** The archive would have to be written when the application is installed or first started. The program folder is not writable then (A52), and in the data folder the archive would
outlive an update, which is the defect in `BACKLOG.md`, item 18. The daemon starts once per session. One call of the bundled `dropf` takes about 2 s **[P]**.

### D28. Tests inside Electron

**Chosen:** Vitest runs with the Electron binary as its Node.js (`ELECTRON_RUN_AS_NODE`), and Playwright drives the unpackaged application. Electron uses another crypto library than Node.js, so a test in plain Node.js could pass while the application cannot read the token (D1).
ESLint is not used: its TypeScript plugin does not support TypeScript 7 **[D]**, and the rules that matter here (who may import what) are a test (`unit/imports.test.ts`).

### D29. Where the packages are built

**Chosen: in Docker, like the archives**, both platforms from one Dockerfile. The maintainer builds a Linux package on Windows and a Windows installer in CI on Linux with the same command. The installer itself cannot be tried this way: under Wine its installation did not finish
**[P]**. It is tried on real Windows, by hand and in CI (B52).

## Requirements

The last column names the test file under `desktop/test/`, or the manual check `M…` in `implementation-plan.md`.

### Project

| # | Stage | Requirement | Check |
|---|---|---|---|
| B1 | S1 | The application is an npm project in `desktop/`. No `pom.xml` mentions it, and `mvn clean verify` needs no Node.js. | review |
| B2 | S1 | The project has the files of "Files" with the contents given in "Contents of the files". Versions in `package.json` are exact, all packages are `devDependencies` (Vite puts the code that is needed into the output), and `package-lock.json` is committed. | `unit/project.test.ts` (versions, lock file), review |
| B3 | S1 | `version` in `desktop/package.json` is the version in the root `pom.xml`. | `unit/project.test.ts` |
| B4 | S1 | `npm run build` writes `out/main/index.cjs`, `out/preload/index.cjs`, `out/renderer/index.html` with one script and one style sheet, and `out/renderer/licenses.md` with the licences of the packages in the page. The main script loads only `electron` and modules of Node.js, the preload script only `electron`. | `e2e/build.test.ts` |
| B5 | S1 | The page contains `react`, `react-dom` with its dependency `scheduler`, and from S4 `uqr`. The main process contains no package. | `e2e/build.test.ts` |

### Commands and tests

| # | Stage | Requirement | Check |
|---|---|---|---|
| B10 | S1 | The commands of the table "Commands" work on Windows and Linux after `npm ci`, with Node.js 26. | in S1 by hand on both systems, from S2 CI |
| B11 | S1 | `npm run dev` builds and starts the application unpackaged, with the data folder `conf/desktop` of the repository. If this folder has no `conf/dropfile-daemon.application.properties`, it is written with `server.port=18190`. So it disturbs neither the daemon of the IDE (18181) nor the script daemons. | review |
| B12 | S1 | Unpackaged, the application starts the daemon with the Java of `JAVA_HOME`, or `java` from `PATH`, and the one jar that matches `dropfile-daemon/target/dropfile-daemon-*.jar`. With none or several, the failure is `java` with "Run `mvn package` first" or "Remove the old jars in dropfile-daemon/target". | `unit/java-command.test.ts` |
| B13 | S1 | The code of the application has no branch for tests. Tests use the environment variable of A50, the files in the data folder, and the possibilities of Playwright. | review |
| B14 | S1 | `scripts/packaged-smoke.mjs` does the steps of "Smoke test of a package" and ends with a code other than 0 if one fails. | M1.1, M1.2, from S9 CI |

### Packages

| # | Stage | Requirement | Check |
|---|---|---|---|
| B20 | S1 | The packages are `dropfile-desktop-windows-x64.exe`, `dropfile-desktop-linux-x64.deb` and `dropfile-desktop-linux-x64.tar.gz`. Their contents are those of "What is installed where". | M1.1 to M1.3 |
| B21 | S1 | The Java runtime and the two jars are the files of the archive built from the same sources. | review of B41 |
| B22 | S1 | The fuses of the Electron binary are set as in `electron-builder.yml`: the binary cannot be used as Node.js, takes no `NODE_OPTIONS` and no `--inspect`, loads the application only from its archive, and checks the archive (Windows). | M1.7 |
| B23 | S1 | The installer offers "only for me" without administrator rights and "for all users", and lets the user change the folder. It makes a Start menu entry. It asks to close a running DropFile, and then ends all programs of the program folder, the daemon included. | M1.1, M1.5 |
| B24 | S1 | The deb installs with `apt install ./dropfile-desktop-linux-x64.deb` on Ubuntu 24.04 with all dependencies, puts `dropf` into `/usr/bin`, and the application starts with a sandboxed page. | M1.2, from S9 CI |
| B25 | S1 | The application starts from the unpacked tar.gz. Where the system forbids user namespaces to ordinary programs, it ends at the start with the message of Chromium about `chrome-sandbox`; `README.md` names the two commands that help (B61). | M1.3 |
| B26 | S1 | Installing a newer package over an old one, and removing the application, leave the data folder as it is. | M1.6 |
| B27 | S1 | The bundled `dropf` and `dropfd` use the data folder and the port of the application, for a data folder with characters outside Latin too. | `scripts/packaged-smoke.mjs` |
| B28 | S1 | Every `-X` option of the scripts `dropfd` and `dropfd.cmd` in `desktop/packaging/bin` has the same default as in `src/main/java-command.ts`. | `unit/java-command.test.ts` |
| B29 | S9 | No file of `desktop/` contains `example.invalid`. Until the maintainer has decided on the address in the deb (see `README.md`, "Open questions"), it stays in `electron-builder.yml`, and nothing is published. | `unit/project.test.ts` |

### Java

| # | Stage | Requirement | Check |
|---|---|---|---|
| B30 | S1 | The daemon runs with `-XX:ActiveProcessorCount=2 -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError -Xmx256m -Xms64m` (D26). | `unit/java-command.test.ts` |
| B31 | S1 | `DROPFILE_DAEMON_CPU_COUNT`, `DROPFILE_DAEMON_RAM_MB_XMX` and `DROPFILE_DAEMON_RAM_MB_XMS` replace the three numbers, as for the launchers of the archives. The application ignores a value that is not a whole number above 0. | `unit/java-command.test.ts` |
| B32 | S1 | The bundled `dropf` runs with one processor, `-Xmx128m -Xms64m` and without a class data archive (D27). The variables `DROPFILE_CLI_CPU_COUNT`, `DROPFILE_CLI_RAM_MB_XMX` and `DROPFILE_CLI_RAM_MB_XMS` apply. | review |

### Release scripts

| # | Stage | Requirement | Check |
|---|---|---|---|
| B40 | S1 | `release/Dockerfile.release.desktop.x64` builds the packages of one platform, given as `TARGET` (`windows` or `linux`), from `desktop/` and the archive of this platform. The host needs only Docker. | running B41 |
| B41 | S1 | `release/release.desktop.windows.x64.sh` and `release/release.desktop.linux.x64.sh` first run the script of the archive, so an old archive can never get into a package, and leave the packages in `release/`. | running them |
| B42 | S1 | `node_modules`, `out` and results of tests are not sent to Docker. `git status` is clean after building, testing and packaging. | running B41 |

### CI

| # | Stage | Requirement | Check |
|---|---|---|---|
| B50 | S2 | A job `desktop` builds the jars and runs `npm test` on Ubuntu and Windows. It has the triggers of the job `test`: pull requests to `main` or `master` and pushes to them. | CI run |
| B51 | S9 | The job `release` waits for `test` and `desktop`, builds the desktop packages after the archives, installs the deb, runs the smoke test on it, and publishes the packages with the archives. | CI run |
| B52 | S9 | After the release, a job on Windows installs the published `.exe` silently and runs the smoke test on it. | CI run |

### Documents

| # | Stage | Requirement | Check |
|---|---|---|---|
| B60 | S9 | `README.md` explains how to move the data of an archive installation to the desktop application ("Texts for the documents"). | docs review |
| B61 | S9 | `README.md`, "Installation" and "Support": the three packages, the installation on both systems, the message about an unknown publisher, the firewall question of Windows, the sandbox step for the tar.gz, where the data is, where `dropf` is, how to remove everything. | docs review |
| B62 | S9 | `README.md`, "Backup and Recovery": which statements are about the archives and which about the data folder; the two `.properties` files hold only changed keys there; how a program started from the menu gets `DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY`. | docs review |
| B63 | S9 | `README.md`, the other places: "Key Features", "CLI-to-Daemon Control Plane" (the desktop application is a second client), "Machines shared with other users" (D8, a port for each user), "Performance" (B30), "Release archives (Docker)" (B41). | docs review |
| B64 | S1 | `CLAUDE.md`: what `desktop/` is, its commands, what has to change together, the version. | docs review |
| B65 | S1 | `development/README.md`: "Desktop application" with the prerequisites, `npm run dev` and its data folder. | docs review |

## Files

New files. The sources of the application are listed in `architecture.md` and `ui.md`, the tests in "Tests" below.

| File | Stage |
|---|---|
| `desktop/package.json`, `desktop/package-lock.json`, `desktop/.npmrc` | S1 |
| `desktop/tsconfig.base.json`, `desktop/tsconfig.node.json`, `desktop/tsconfig.renderer.json` | S1 |
| `desktop/vite.main.config.ts`, `desktop/vite.preload.config.ts`, `desktop/vite.renderer.config.ts`, `desktop/vitest.config.ts`, `desktop/playwright.config.ts` | S1 |
| `desktop/scripts/unit.mjs`, `desktop/scripts/dev.mjs`, `desktop/scripts/render-icons.cjs`, `desktop/scripts/packaged-smoke.mjs` | S1 |
| `desktop/assets/icon.png`, `desktop/assets/tray-running.png`, `desktop/assets/tray-stopped.png`, `desktop/assets/tray-problem.png`, the last three also with `@1.25x`, `@1.5x`, `@2x` and `@3x` | S1 |
| `desktop/electron-builder.yml` | S1 |
| `desktop/packaging/bin/linux/dropf`, `desktop/packaging/bin/linux/dropfd`, `desktop/packaging/bin/windows/dropf.cmd`, `desktop/packaging/bin/windows/dropfd.cmd`, `desktop/packaging/linux/dropf` | S1 |
| `release/Dockerfile.release.desktop.x64`, `release/Dockerfile.release.desktop.x64.dockerignore`, `release/release.desktop.windows.x64.sh`, `release/release.desktop.linux.x64.sh` | S1 |

Changed files.

| File | Stage | Change |
|---|---|---|
| `.gitignore` | S1 | `desktop/node_modules/`, `desktop/out/`, `desktop/test-results/`, `release/dropfile-desktop-*` |
| `CLAUDE.md`, `development/README.md` | S1 | B64, B65 |
| `.github/workflows/ci-cd.yml` | S2, S9 | B50; B51 and B52 |
| `README.md` | S9 | B60 to B63 |

Nothing changes in `pom.xml`, the four modules, the existing release scripts and the existing Dockerfiles.

## Commands

Run in `desktop/`. `npm ci` comes first. Electron is downloaded when it is needed for the first time.

| Command | What it does |
|---|---|
| `npm run typecheck` | Checks the types of the main process and the tests, then of the page |
| `npm run build` | Writes `out/` |
| `npm run dev` | B11. There is no development server on purpose: the page would then have another origin and another Content Security Policy than in the package |
| `npm run unit` | `test/unit`, inside Electron |
| `npm run integration` | `test/integration`, inside Electron, with the real daemon. Needs Java 25 and `mvn package` |
| `npm run e2e` | Builds, then `test/e2e` with Playwright. Some tests start the real daemon. On Linux without a screen: `xvfb-run -a npm run e2e` |
| `npm test` | All of the above except `dev` |
| `npm run icons` | Writes `assets/` again from the drawing in `scripts/render-icons.cjs` |

## Contents of the files

Tried on 2026-12-31 exactly as they stand here, with a stand-in application of a few hundred lines in `src/` **[P]**: `npm ci` and the commands `typecheck`, `build`, `unit`, `e2e` (one test each), `icons` and `dev` on Windows 11; the Dockerfile for both platforms; the deb and the tar.gz in a
container with Ubuntu 24.04; the unpacked Windows application and its fuses; `dropf` and `dropfd` on both systems with a data folder in Cyrillic and Chinese. Not tried: the installer on a real Windows (M1.1), the AppArmor profile (M1.2), the two release scripts as a whole (B41).

`desktop/package.json`

```json
{
  "name": "dropfile-desktop",
  "productName": "DropFile",
  "version": "1.40.0",
  "description": "DropFile with a window: daemon, Java runtime and dropf in one package",
  "author": "DropFile",
  "homepage": "https://github.com/inf4nt/DropFile",
  "license": "UNLICENSED",
  "private": true,
  "type": "module",
  "main": "out/main/index.cjs",
  "desktopName": "io.github.inf4nt.dropfile.desktop",
  "engines": { "node": ">=26" },
  "scripts": {
    "typecheck": "tsc -p tsconfig.node.json && tsc -p tsconfig.renderer.json",
    "build": "vite build -c vite.main.config.ts && vite build -c vite.preload.config.ts && vite build -c vite.renderer.config.ts",
    "dev": "npm run build && node scripts/dev.mjs",
    "icons": "electron scripts/render-icons.cjs",
    "unit": "node scripts/unit.mjs test/unit",
    "integration": "node scripts/unit.mjs test/integration",
    "e2e": "npm run build && playwright test",
    "test": "npm run typecheck && npm run unit && npm run integration && npm run e2e"
  },
  "devDependencies": {
    "@playwright/test": "1.66.1",
    "@types/node": "26.6.12",
    "@types/react": "19.3.4",
    "@types/react-dom": "19.3.0",
    "@vitejs/plugin-react": "6.4.0",
    "electron": "45.8.3",
    "electron-builder": "26.18.0",
    "react": "19.3.1",
    "react-dom": "19.3.1",
    "typescript": "7.1.2",
    "uqr": "0.1.3",
    "vite": "8.4.6",
    "vitest": "5.1.2"
  }
}
```

`desktop/.npmrc`

```ini
ignore-scripts=true
save-exact=true
```

`desktop/tsconfig.base.json`

```json
{
  "compilerOptions": {
    "target": "es2024",
    "module": "esnext",
    "moduleResolution": "bundler",
    "strict": true,
    "noUncheckedIndexedAccess": true,
    "exactOptionalPropertyTypes": true,
    "noEmit": true,
    "skipLibCheck": true,
    "isolatedModules": true,
    "verbatimModuleSyntax": true,
    "noUnusedLocals": true,
    "noUnusedParameters": true
  }
}
```

`desktop/tsconfig.node.json`

```json
{
  "extends": "./tsconfig.base.json",
  "compilerOptions": { "lib": ["es2024", "dom"], "types": ["node"] },
  "include": ["src/main", "src/preload", "src/shared", "test", "*.config.ts"]
}
```

`desktop/tsconfig.renderer.json`

```json
{
  "extends": "./tsconfig.base.json",
  "compilerOptions": { "lib": ["es2024", "dom", "dom.iterable"], "types": ["vite/client"], "jsx": "react-jsx" },
  "include": ["src/renderer", "src/shared"]
}
```

`desktop/vite.main.config.ts`

```ts
import { defineConfig } from 'vite';

export default defineConfig({
  publicDir: false,
  ssr: { noExternal: true, external: ['electron'] },
  build: {
    ssr: 'src/main/index.ts',
    target: 'node24',
    outDir: 'out/main',
    emptyOutDir: true,
    minify: false,
    rolldownOptions: { output: { format: 'cjs', entryFileNames: 'index.cjs', codeSplitting: false } },
  },
});
```

`desktop/vite.preload.config.ts`

```ts
import { defineConfig } from 'vite';

// A build of its own: a sandboxed preload script cannot load a second file.
export default defineConfig({
  publicDir: false,
  ssr: { noExternal: true, external: ['electron'] },
  build: {
    ssr: 'src/preload/index.ts',
    target: 'chrome156',
    outDir: 'out/preload',
    emptyOutDir: true,
    minify: false,
    rolldownOptions: { output: { format: 'cjs', entryFileNames: 'index.cjs', codeSplitting: false } },
  },
});
```

`desktop/vite.renderer.config.ts`

```ts
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

export default defineConfig({
  root: 'src/renderer',
  base: '/',
  plugins: [react()],
  build: {
    target: 'chrome156',
    outDir: '../../out/renderer',
    emptyOutDir: true,
    assetsInlineLimit: 0,
    modulePreload: false,
    sourcemap: false,
    license: { fileName: 'licenses.md' },
  },
});
```

`desktop/vitest.config.ts`

```ts
import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: { include: ['test/unit/**/*.test.ts', 'test/integration/**/*.test.ts'], environment: 'node' },
});
```

`desktop/playwright.config.ts`

```ts
import { defineConfig } from '@playwright/test';

export default defineConfig({ testDir: 'test/e2e', workers: 1, reporter: 'line', timeout: 60_000 });
```

`desktop/scripts/unit.mjs`

```js
// Runs Vitest with the Electron binary as Node.js, because Electron has another crypto library than Node.js.
import { spawnSync } from 'node:child_process';
import electron from 'electron';

const result = spawnSync(electron, ['node_modules/vitest/vitest.mjs', 'run', ...process.argv.slice(2)], {
  stdio: 'inherit',
  env: { ...process.env, ELECTRON_RUN_AS_NODE: '1' },
});
process.exitCode = result.status ?? 1;
```

`desktop/scripts/dev.mjs`

```js
// Starts the unpackaged application with data of its own in conf/desktop.
import { spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import electron from 'electron';

const project = path.resolve(import.meta.dirname, '..');
const data = process.env.DROPFILE_DESKTOP_DATA_DIRECTORY ?? path.resolve(project, '../conf/desktop');
const properties = path.join(data, 'conf', 'dropfile-daemon.application.properties');
if (!existsSync(properties)) {
  mkdirSync(path.dirname(properties), { recursive: true });
  writeFileSync(properties, 'server.port=18190\n');
}

const result = spawnSync(electron, [project, ...process.argv.slice(2)], {
  stdio: 'inherit',
  env: { ...process.env, DROPFILE_DESKTOP_DATA_DIRECTORY: data },
});
process.exitCode = result.status ?? 1;
```

`desktop/scripts/render-icons.cjs`

```js
// Draws the icons with Electron itself and writes them to assets/.
const { app, BrowserWindow } = require('electron');
const fs = require('node:fs');
const path = require('node:path');

const assets = path.join(__dirname, '..', 'assets');
const drop = 'M32 6 C32 6 12 28 12 41 A20 20 0 0 0 52 41 C52 28 32 6 32 6 Z';
const arrow = 'M32 26 V46 M23 38 L32 47 L41 38';
const svg = content => `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">${content}</svg>`;

const icon = svg(
  '<rect width="64" height="64" rx="14" fill="#1f6feb"/>' +
  `<path d="${drop}" fill="#fff"/>` +
  `<path d="${arrow}" fill="none" stroke="#1f6feb" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>`);
const tray = badge => svg(
  `<path d="${drop}" fill="#1f6feb" stroke="#fff" stroke-width="3"/>` +
  (badge ? `<circle cx="49" cy="49" r="13" fill="${badge}" stroke="#fff" stroke-width="3"/>` : ''));

const pictures = [['icon.png', icon, 512]];
for (const [state, badge] of [['running', ''], ['stopped', '#8b949e'], ['problem', '#d1242f']]) {
  for (const [suffix, size] of [['', 16], ['@1.25x', 20], ['@1.5x', 24], ['@2x', 32], ['@3x', 48]]) {
    pictures.push([`tray-${state}${suffix}.png`, tray(badge), size]);
  }
}

app.disableHardwareAcceleration();
app.whenReady().then(async () => {
  fs.mkdirSync(assets, { recursive: true });
  const window = new BrowserWindow({ show: false, webPreferences: { sandbox: true } });
  await window.loadURL('data:text/html,<!doctype html>');
  for (const [name, source, size] of pictures) {
    const url = 'data:image/svg+xml;base64,' + Buffer.from(source).toString('base64');
    const png = await window.webContents.executeJavaScript(`(async () => {
      const image = new Image();
      image.src = ${JSON.stringify(url)};
      await image.decode();
      const canvas = document.createElement('canvas');
      canvas.width = canvas.height = ${size};
      canvas.getContext('2d').drawImage(image, 0, 0, ${size}, ${size});
      return canvas.toDataURL('image/png');
    })()`);
    fs.writeFileSync(path.join(assets, name), Buffer.from(png.split(',')[1], 'base64'));
  }
  app.quit();
});
```

`desktop/electron-builder.yml`

```yaml
appId: io.github.inf4nt.dropfile
productName: DropFile
directories:
  output: dist
  buildResources: assets
files:
  - out/**
  - assets/**
  - package.json
asar: true
electronLanguages:
  - en-US
npmRebuild: false
publish: null
electronFuses:
  runAsNode: false
  enableCookieEncryption: false
  enableNodeOptionsEnvironmentVariable: false
  enableNodeCliInspectArguments: false
  enableEmbeddedAsarIntegrityValidation: true
  onlyLoadAppFromAsar: true
  grantFileProtocolExtraPrivileges: false
extraResources:
  - from: payload
    to: dropfile
win:
  target:
    - nsis
nsis:
  artifactName: dropfile-desktop-windows-x64.${ext}
  oneClick: false
  perMachine: false
  allowToChangeInstallationDirectory: true
  deleteAppDataOnUninstall: false
  differentialPackage: false
  packElevateHelper: false
linux:
  target:
    - deb
    - tar.gz
  artifactName: dropfile-desktop-linux-x64.${ext}
  executableName: dropfile-desktop
  syncDesktopName: true
  category: Network
  synopsis: Peer-to-peer file sharing
  maintainer: DropFile maintainer <address-not-decided@example.invalid>
deb:
  packageCategory: net
  depends:
    - libgtk-3-0
    - libnotify4
    - libnss3
    - libxss1
    - libxtst6
    - xdg-utils
    - libatspi2.0-0
    - libuuid1
    - libsecret-1-0
    - libgbm1
    - libasound2t64 | libasound2
  fpm:
    - packaging/linux/dropf=/usr/bin/dropf
```

`desktop/packaging/bin/linux/dropf`

```sh
#!/usr/bin/env sh
set -e

SCRIPT_PATH=$(realpath "$0" 2>/dev/null || readlink -f "$0")
PROGRAM_HOME=$(dirname -- "$(dirname -- "$SCRIPT_PATH")")

case "${XDG_DATA_HOME:-}" in
    /*) DATA="$XDG_DATA_HOME/dropfile" ;;
    *) DATA="$HOME/.local/share/dropfile" ;;
esac
case "${DROPFILE_DESKTOP_DATA_DIRECTORY:-}" in
    /*) DATA="$DROPFILE_DESKTOP_DATA_DIRECTORY" ;;
esac

export DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY="${DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY:-$DATA/conf}"
export DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY="${DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY:-$DATA/conf}"
export SPRING_CONFIG_ADDITIONALLOCATION="optional:file:$DATA/conf/dropfile-cli.application.properties"

# Java opens files with other characters in their names only in a UTF-8 locale.
case "${LC_ALL:-${LC_CTYPE:-${LANG:-}}}" in
    *[Uu][Tt][Ff]-8* | *[Uu][Tt][Ff]8*) ;;
    *) export LC_ALL=C.UTF-8 ;;
esac

exec "$PROGRAM_HOME/runtime/bin/java" \
    "-XX:ActiveProcessorCount=${DROPFILE_CLI_CPU_COUNT:-1}" \
    "-Xmx${DROPFILE_CLI_RAM_MB_XMX:-128}m" \
    "-Xms${DROPFILE_CLI_RAM_MB_XMS:-64}m" \
    "-Ddropfile.home=$PROGRAM_HOME" \
    -jar "$PROGRAM_HOME/jars/cli/dropfile-cli.jar" \
    "$@"
```

`desktop/packaging/bin/linux/dropfd`

```sh
#!/usr/bin/env sh
set -e

SCRIPT_PATH=$(realpath "$0" 2>/dev/null || readlink -f "$0")
PROGRAM_HOME=$(dirname -- "$(dirname -- "$SCRIPT_PATH")")

case "${XDG_DATA_HOME:-}" in
    /*) DATA="$XDG_DATA_HOME/dropfile" ;;
    *) DATA="$HOME/.local/share/dropfile" ;;
esac
case "${DROPFILE_DESKTOP_DATA_DIRECTORY:-}" in
    /*) DATA="$DROPFILE_DESKTOP_DATA_DIRECTORY" ;;
esac

export DROPFILE_DAEMON_APPLICATION_HOME_DIRECTORY="$DATA"
export DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY="${DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY:-$DATA/conf}"
export DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY="${DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY:-$DATA/conf}"
export SPRING_CONFIG_ADDITIONALLOCATION="optional:file:$DATA/conf/dropfile-daemon.application.properties"

# Java opens files with other characters in their names only in a UTF-8 locale.
case "${LC_ALL:-${LC_CTYPE:-${LANG:-}}}" in
    *[Uu][Tt][Ff]-8* | *[Uu][Tt][Ff]8*) ;;
    *) export LC_ALL=C.UTF-8 ;;
esac

# The daemon writes its log to ./logs.
mkdir -p "$DATA"
cd "$DATA"

exec "$PROGRAM_HOME/runtime/bin/java" \
    "-XX:ActiveProcessorCount=${DROPFILE_DAEMON_CPU_COUNT:-2}" \
    -XX:+UseSerialGC \
    -XX:+ExitOnOutOfMemoryError \
    "-Xmx${DROPFILE_DAEMON_RAM_MB_XMX:-256}m" \
    "-Xms${DROPFILE_DAEMON_RAM_MB_XMS:-64}m" \
    -jar "$PROGRAM_HOME/jars/daemon/dropfile-daemon.jar" \
    "$@"
```

`desktop/packaging/bin/windows/dropf.cmd`

```bat
@echo off
setlocal

for %%I in ("%~dp0..") do set "PROGRAM_HOME=%%~fI"

if not defined DROPFILE_DESKTOP_DATA_DIRECTORY set "DROPFILE_DESKTOP_DATA_DIRECTORY=%LOCALAPPDATA%\DropFile"
if not defined DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY set "DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY=%DROPFILE_DESKTOP_DATA_DIRECTORY%\conf"
if not defined DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY set "DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY=%DROPFILE_DESKTOP_DATA_DIRECTORY%\conf"
if not defined DROPFILE_CLI_CPU_COUNT set "DROPFILE_CLI_CPU_COUNT=1"
if not defined DROPFILE_CLI_RAM_MB_XMX set "DROPFILE_CLI_RAM_MB_XMX=128"
if not defined DROPFILE_CLI_RAM_MB_XMS set "DROPFILE_CLI_RAM_MB_XMS=64"

rem Data paths go through the environment: java.exe reads its arguments in the ANSI code page.
set "SPRING_CONFIG_ADDITIONALLOCATION=optional:file:%DROPFILE_DESKTOP_DATA_DIRECTORY%\conf\dropfile-cli.application.properties"

"%PROGRAM_HOME%\runtime\bin\java.exe" ^
        "-XX:ActiveProcessorCount=%DROPFILE_CLI_CPU_COUNT%" ^
        "-Xmx%DROPFILE_CLI_RAM_MB_XMX%m" ^
        "-Xms%DROPFILE_CLI_RAM_MB_XMS%m" ^
        "-Ddropfile.home=%PROGRAM_HOME%" ^
        -jar "%PROGRAM_HOME%\jars\cli\dropfile-cli.jar" ^
        %*
```

`desktop/packaging/bin/windows/dropfd.cmd`

```bat
@echo off
setlocal

for %%I in ("%~dp0..") do set "PROGRAM_HOME=%%~fI"

if not defined DROPFILE_DESKTOP_DATA_DIRECTORY set "DROPFILE_DESKTOP_DATA_DIRECTORY=%LOCALAPPDATA%\DropFile"
if not defined DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY set "DROPFILE_DAEMON_DAEMON_SECRETS_DIRECTORY=%DROPFILE_DESKTOP_DATA_DIRECTORY%\conf"
if not defined DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY set "DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY=%DROPFILE_DESKTOP_DATA_DIRECTORY%\conf"
if not defined DROPFILE_DAEMON_CPU_COUNT set "DROPFILE_DAEMON_CPU_COUNT=2"
if not defined DROPFILE_DAEMON_RAM_MB_XMX set "DROPFILE_DAEMON_RAM_MB_XMX=256"
if not defined DROPFILE_DAEMON_RAM_MB_XMS set "DROPFILE_DAEMON_RAM_MB_XMS=64"

rem Data paths go through the environment: java.exe reads its arguments in the ANSI code page.
set "DROPFILE_DAEMON_APPLICATION_HOME_DIRECTORY=%DROPFILE_DESKTOP_DATA_DIRECTORY%"
set "SPRING_CONFIG_ADDITIONALLOCATION=optional:file:%DROPFILE_DESKTOP_DATA_DIRECTORY%\conf\dropfile-daemon.application.properties"

rem The daemon writes its log to .\logs.
if not exist "%DROPFILE_DESKTOP_DATA_DIRECTORY%" mkdir "%DROPFILE_DESKTOP_DATA_DIRECTORY%"
cd /d "%DROPFILE_DESKTOP_DATA_DIRECTORY%"

"%PROGRAM_HOME%\runtime\bin\java.exe" ^
        "-XX:ActiveProcessorCount=%DROPFILE_DAEMON_CPU_COUNT%" ^
        -XX:+UseSerialGC ^
        -XX:+ExitOnOutOfMemoryError ^
        "-Xmx%DROPFILE_DAEMON_RAM_MB_XMX%m" ^
        "-Xms%DROPFILE_DAEMON_RAM_MB_XMS%m" ^
        -jar "%PROGRAM_HOME%\jars\daemon\dropfile-daemon.jar" ^
        %*
```

`desktop/packaging/linux/dropf`

```sh
#!/bin/sh
exec /opt/DropFile/resources/dropfile/bin/dropf "$@"
```

`release/Dockerfile.release.desktop.x64`

```dockerfile
# Packs the desktop application for one platform: --build-arg TARGET=windows or TARGET=linux.
# The jars and the Java runtime come from the finished archive of this platform in release/.
FROM node:26.15.1-bookworm-slim AS builder
# binutils and xz-utils are for the deb, Wine is for the uninstaller of the Windows installer.
RUN dpkg --add-architecture i386 \
    && apt-get update \
    && apt-get install -y --no-install-recommends binutils wine wine32:i386 wine64 xz-utils \
    && rm -rf /var/lib/apt/lists/*
ENV USE_SYSTEM_WINE=true WINEDEBUG=-all
WORKDIR /desktop
COPY desktop/package.json desktop/package-lock.json desktop/.npmrc ./
RUN npm ci --no-audit --no-fund
COPY desktop/ ./
RUN npm run build
# Only here, so that both platforms share the layers above.
ARG TARGET
COPY release/dropfile-${TARGET}-x64.tar.gz /tmp/bundle.tar.gz
RUN mkdir payload \
    && tar -xzf /tmp/bundle.tar.gz -C /tmp dropfile/runtime dropfile/jars \
    && mv /tmp/dropfile/runtime /tmp/dropfile/jars payload/ \
    && cp -r packaging/bin/${TARGET} payload/bin \
    && find payload/bin packaging/linux -type f ! -name '*.cmd' -exec sed -i 's/\r$//' {} + \
    && chmod 755 payload/bin/* packaging/linux/* \
    && npx electron-builder --${TARGET} --x64 --publish never \
    && mkdir /result \
    && mv dist/dropfile-desktop-* /result/

FROM scratch

COPY --from=builder /result/ /

CMD ["echo", "Done"]
```

`release/Dockerfile.release.desktop.x64.dockerignore`

```
desktop/node_modules
desktop/out
desktop/test-results
```

`release/release.desktop.windows.x64.sh`

```sh
#!/bin/sh
set -e

REAL_SCRIPT_PATH=$(realpath "$0" 2>/dev/null || readlink -f "$0")
SCRIPT_DIR=$(dirname "$REAL_SCRIPT_PATH")
cd "$SCRIPT_DIR"

IMAGE_NAME="dropfile-release-desktop-windows-x64"
DOCKERFILE_NAME="Dockerfile.release.desktop.x64"
PACKAGE_NAME="dropfile-desktop-windows-x64.exe"

# The package takes the jars and the Java runtime from the archive.
sh ./release.windows.x64.sh

docker build -t "$IMAGE_NAME" --build-arg TARGET=windows --file "$DOCKERFILE_NAME" ..

docker create --name extractor "$IMAGE_NAME"
docker cp extractor:"/$PACKAGE_NAME" "./$PACKAGE_NAME"
docker rm extractor
```

`release/release.desktop.linux.x64.sh`

```sh
#!/bin/sh
set -e

REAL_SCRIPT_PATH=$(realpath "$0" 2>/dev/null || readlink -f "$0")
SCRIPT_DIR=$(dirname "$REAL_SCRIPT_PATH")
cd "$SCRIPT_DIR"

IMAGE_NAME="dropfile-release-desktop-linux-x64"
DOCKERFILE_NAME="Dockerfile.release.desktop.x64"
DEB_NAME="dropfile-desktop-linux-x64.deb"
ARCHIVE_NAME="dropfile-desktop-linux-x64.tar.gz"

# The packages take the jars and the Java runtime from the archive.
sh ./release.linux.x64.sh

docker build -t "$IMAGE_NAME" --build-arg TARGET=linux --file "$DOCKERFILE_NAME" ..

docker create --name extractor "$IMAGE_NAME"
docker cp extractor:"/$DEB_NAME" "./$DEB_NAME"
docker cp extractor:"/$ARCHIVE_NAME" "./$ARCHIVE_NAME"
docker rm extractor
```

Notes on these files:

- `dropf.cmd` and `dropfd.cmd` take `DROPFILE_DESKTOP_DATA_DIRECTORY` as it is. The application and the `sh` scripts ignore a value that is not an absolute path (A50).
- `desktopName` and `syncDesktopName` give the `.desktop` file the name of the application id. Without that a Linux desktop does not connect the window with its icon and its notifications **[D]**.
- The application id is part of the identity of the installation: the installer derives its registry key from it, so a changed id would install a second copy **[D]**. It has to be decided before the first release.
- `libgbm1` and `libasound2t64 | libasound2` are not in the default list of electron-builder; without them the application does not start on a minimal Ubuntu 24.04 **[P]**.
- One picture of 512×512 is enough for the installer and for all sizes of the Linux menus **[P]**.

## Tests

| Folder | Runs in | What it tests |
|---|---|---|
| `test/unit` | Vitest inside Electron, no window | Modules without Electron, page logic without React |
| `test/integration` | the same | The real daemon jar: token, start, stop, all endpoints |
| `test/e2e` | Playwright with the unpackaged application | Screens, dialogs, security, lifecycle |
| `test/support` | no tests | `fake-daemon.ts`, `real-daemon.ts`, `launch-app.ts`, `daemon-files.ts` |

- `daemon-files.ts` writes a data folder as the daemon does: `.installation.json`, and `.daemon.bin` encrypted with the derivation of `architecture.md`, "Reading the token". Web Crypto can encrypt with this algorithm in Electron and in Node.js 26 **[P]**.
- `fake-daemon.ts` is an HTTP server on a free port that writes such a folder with `server.port` in it. It answers like the daemon: `404` without the right token, `400` with plain text, JSON otherwise; it records the requests, and a test can set the
  answer of an endpoint, delay it, change the token or stop the server. The application finds a daemon that is already running and attaches (A60), so no test code is needed in it.
- `real-daemon.ts` starts the jar with a temporary data folder, a free port and `dropfile.daemon.multicast.enabled=false`, so that a test neither finds nor answers a real installation in the network.
- `launch-app.ts` calls `_electron.launch` with `chromiumSandbox: true`. Without it Playwright adds `--no-sandbox` **[P]**, and A11 ends the application.
- System dialogs, message boxes, the clipboard, `shell` and notifications are replaced with `app.evaluate`, by assigning to the property (`dialog.showOpenDialog = …`) **[P]**. The code of the application therefore calls them as properties of the
  Electron module at the time of the call, and never keeps a copy of the function.
- Rows are found by `data-row-id`, never by position, because the table renders only the visible ones.
- The dark theme is set with `page.emulateMedia({ colorScheme: 'dark' })`; `nativeTheme.themeSource` has no effect under Playwright **[P]**.
- A drop is a `DragEvent` with a `DataTransfer` that is filled from an `<input type="file">` **[P]**. A real drag from the file manager cannot be simulated; it is M5.2.

## Smoke test of a package

`node desktop/scripts/packaged-smoke.mjs <executable>` checks an installed or unpacked application from outside. The fuses keep Playwright out of the package, so the script uses only what every user has: files, the port, and the bundled `dropf`.

1. Make a temporary data folder with characters outside Latin in its name. Write `server.port` with a free port and `dropfile.daemon.multicast.enabled=false` into `conf/dropfile-daemon.application.properties`, and `{"closeAction":"quit"}` into `ui/settings.json`.
2. Remember name, size and time of every file in the program folder.
3. Start the executable with `DROPFILE_DESKTOP_DATA_DIRECTORY`.
4. Wait up to 90 s until `logs/dropfile-desktop.log` shows a successful call of an endpoint that only the page asks for (`shareList`, from S3 `trustedOut`). This proves that the page was loaded, the bridge works and the token was read.
5. Run the bundled `dropf` with `daemon status --list` and the same variable. The exit code is 0, and the output has the port.
6. Compare the program folder with step 2: nothing was added, changed or removed (A52).
7. Close the application as a user would: `taskkill /PID <pid>` without `/F` on Windows, which closes the window **[P]**, `SIGTERM` on Linux. Within 20 s the process has ended with code 0 and nobody listens on the port.
8. Delete the temporary folder and print the time from start to step 4.

## What is installed where

| | Windows | Linux, deb |
|---|---|---|
| Program | `%LOCALAPPDATA%\Programs\DropFile`, for all users `%ProgramFiles%\DropFile` | `/opt/DropFile` |
| Application | `DropFile.exe`, `resources\app.asar` | `dropfile-desktop`, `resources/app.asar` |
| Daemon, CLI, Java | `resources\dropfile\jars`, `resources\dropfile\runtime` | `resources/dropfile/jars`, `resources/dropfile/runtime` |
| `dropf` | `resources\dropfile\bin\dropf.cmd`, not in `PATH` | `/usr/bin/dropf` |
| Menu | Start menu, "DropFile" | `/usr/share/applications/io.github.inf4nt.dropfile.desktop`, icons under `/usr/share/icons/hicolor` |
| System | an entry in "Apps" for the removal | `/etc/apparmor.d/dropfile-desktop` where AppArmor supports it |
| Data (A50) | `%LOCALAPPDATA%\DropFile` | `~/.local/share/dropfile` |
| Downloads (A56) | `Downloads\DropFile` of the user | `Downloads/DropFile` of the user |

The program folder is only read. Two users of one machine share the program and have a data folder, a daemon and a port each.

The installer does not change `PATH`. The screen "Daemon" shows the path of `dropf` with "Copy".

Sizes with these files and the jars of version 1.40.0 **[P]**, in millions of bytes:

| Package | Size | Installed |
|---|---|---|
| `dropfile-desktop-windows-x64.exe` | 160 MB | 559 MB |
| `dropfile-desktop-linux-x64.deb` | 184 MB | 524 MB |
| `dropfile-desktop-linux-x64.tar.gz` | 218 MB | 524 MB |

About 325 MB of the Windows installation are Electron, 188 MB the Java runtime and 46 MB the two jars. The packages are already without the other 54 languages of Chromium (`electronLanguages`).

## CI

`.github/workflows/ci-cd.yml`: the job `desktop` from S2, the rest from S9. **[?]** Everything here is checked by the first runs in these stages; the image `ubuntu-latest` is Ubuntu 26.04 at the time of writing **[D]**.

```yaml
  desktop:
    strategy:
      fail-fast: false
      matrix:
        os: [ ubuntu-latest, windows-latest ]
    runs-on: ${{ matrix.os }}
    defaults:
      run:
        shell: bash
    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up JDK 25
        uses: actions/setup-java@v6
        with:
          java-version: '25'
          distribution: 'temurin'

      - name: Set up Node.js
        uses: actions/setup-node@v7
        with:
          node-version: '26'
          cache: npm
          cache-dependency-path: desktop/package-lock.json

      - name: Build the jars
        run: mvn -DskipTests package

      - name: Install the packages
        working-directory: desktop
        run: npm ci

      # The sandbox of Chromium needs user namespaces. The deb brings an AppArmor profile; the binary in node_modules has none.
      - name: Allow user namespaces
        if: runner.os == 'Linux'
        run: |
          sudo sysctl -w kernel.apparmor_restrict_unprivileged_userns=0
          sudo apt-get update && sudo apt-get install -y xvfb

      - name: Test on Linux
        if: runner.os == 'Linux'
        working-directory: desktop
        run: xvfb-run -a npm test

      - name: Test on Windows
        if: runner.os == 'Windows'
        working-directory: desktop
        run: npm test
```

In the job `release`:

- `needs: [test, desktop]` (from S9; until then a failure of `desktop` does not stop the release of the archives).
- The loop builds `linux.x64 macos.x64 windows.x64 portable desktop.linux.x64 desktop.windows.x64`. The archives are built a second time by B41; all layers come from the cache then.
- `mv release/dropfile-*.tar.gz release/dropfile-desktop-*.deb release/dropfile-desktop-*.exe dist/`
- Before publishing, in a step of its own: `sudo apt-get update`, `sudo apt-get install -y xvfb ./dist/dropfile-desktop-linux-x64.deb`, then `xvfb-run -a node desktop/scripts/packaged-smoke.mjs /opt/DropFile/dropfile-desktop`, after `actions/setup-node`. Here user namespaces are **not** allowed by hand, so the step also proves the AppArmor profile.
- `files: dist/dropfile-*`, and three more lines in the text of the release: "Desktop application for Windows x64 (installer, includes JRE)", "Desktop application for Linux x64 (.deb, includes JRE)", "Desktop application for Linux x64 (.tar.gz, includes JRE)".

A new job `desktop-installer`, `needs: release`, `runs-on: windows-latest`, only for a push:

```yaml
    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up Node.js
        uses: actions/setup-node@v7
        with:
          node-version: '26'

      - name: Install the published package and try it
        shell: pwsh
        env:
          GH_TOKEN: ${{ github.token }}
        run: |
          gh release download nightly --pattern dropfile-desktop-windows-x64.exe
          Start-Process -Wait -FilePath .\dropfile-desktop-windows-x64.exe -ArgumentList '/S', '/currentuser'
          node desktop/scripts/packaged-smoke.mjs "$env:LOCALAPPDATA\Programs\DropFile\DropFile.exe"
```

It runs after publishing, because the nightly release is a preview and the installer cannot be tried on Linux. If it fails, the run is red and the maintainer removes the file.

## Texts for the documents

The wording is up to the implementer; these facts have to be in it.

**B60, moving from an archive.** Nothing is taken over automatically. By hand: stop the daemon of the archive (`dropf shutdown`) and quit the application; copy `.installation.json`, `.node.identity.bin`, `.trustin.bin`, `.trustout.bin`, `share.entries.json` and `download.entries.json` from
`conf/` of the archive to `conf/` of the data folder, over the files there; start the application. The two `.properties` files are not copied, because those of the archives contain every key and would hide the defaults of later versions; own changes are entered again. Afterwards only one of the
two is used, since both have the same identity for the peers. Downloaded files stay where they are.

**B61, installation.**
- Windows: the installer is not signed. SmartScreen says that the publisher is unknown; "More info" and "Run anyway" continue. The first start of the daemon can bring the question of the Windows firewall about `java.exe` **[?]** (M1.1): without a permission other machines cannot connect. "For all users" is the way out
  when the user name contains characters that the Java runtime cannot handle.
- Quit DropFile before an update: the installer ends a running daemon at once, and running downloads are interrupted.
- deb: `sudo apt install ./dropfile-desktop-linux-x64.deb`, removal with `sudo apt remove dropfile-desktop`.
- tar.gz: unpack it anywhere and start `dropfile-desktop`. If it ends with a message about `chrome-sandbox`: `sudo chown root:root chrome-sandbox` and `sudo chmod 4755 chrome-sandbox` in the unpacked folder. DropFile does not run with `--no-sandbox`.
- Data: the table "What is installed where". Removing the application keeps the data folder; to remove everything, delete it by hand.
- `dropf`: on Linux `/usr/bin/dropf`. A link `~/.local/bin/dropf` of an archive installation comes first in `PATH` and hides it. On Windows the path is on the screen "Daemon".
- Memory: about 350 to 550 MB for the window and 190 MB for the daemon, measured as working sets, in which shared pages count several times.
- Tested on: what M9.1 has shown.

**B62, backup and seed.** "Everything lives in the `dropfile/` folder" is true for the archives only. For the desktop application the backup is the data folder. In "What is in `conf/`" the two `.properties` files get the note that the desktop application keeps only changed keys in them.
In "Keeping the seed outside the folder": a program started from the menu does not read the profile of the shell. On Windows `setx` is enough after signing in again. On Linux the variable goes into `~/.config/environment.d/dropfile.conf` **[?]** (M9.4).

**B64, `CLAUDE.md`.** In "Build & test": `cd desktop`, `npm ci`, `npm test`, `npm run dev`; Node.js 26. In "Architecture": a third client of the shared code, `desktop/` (Electron, not a Maven module), with a pointer to `specs/electron/`; `/api/*` is used by the CLI and by the desktop application.
What has to change together: a DTO or an endpoint of `controller/api` with `desktop/src/shared/model.ts`, `desktop/src/main/decode.ts` and `desktop/src/main/daemon-endpoints.ts`; the labels and the derivation of `CryptoFileOperations` with `desktop/src/main/token-reader.ts`; the options of the
launchers with `desktop/packaging/bin`. In the rule about the version: also `desktop/package.json` and `desktop/package-lock.json` (`npm version <version> --no-git-tag-version`).

**B65, `development/README.md`.** Prerequisites: Node.js 26, Java 25, `mvn package`. `npm run dev` with the port 18190 and the data in `conf/desktop`; the variable `DROPFILE_DESKTOP_DATA_DIRECTORY` for a second instance, which needs another `server.port` in its properties file.

## Upgrading Electron

Electron 45 is supported until 2027-04-27, and a new major version comes every eight weeks **[D]**. To upgrade: change the version of `electron`, set `target` in the three Vite configurations to the Node.js and Chromium versions of the release, run `npm test`, build the packages and do M1.1 and M1.2.
The unit test of the token reader shows at once if the crypto library has changed. Between two upgrades, security releases of the same major version only need the first and the last steps.

## macOS

Described, not implemented and not tested; no stage contains it. What is different:

- The package has to be built on macOS, because code signing works only there **[D]**. An unsigned application is blocked by Gatekeeper until the user allows it, and on Apple silicon it does not start at all without at least an ad hoc signature **[?]**.
- The release has only an x64 runtime for macOS (`release/Dockerfile.release.macos.x64`), so an Apple silicon build needs a second one.
- The data folder would be `~/Library/Application Support/DropFile`.
- The application menu cannot be removed: on macOS copy and paste in text fields come from the menu **[D]**. A18 needs a small menu there.
- Closing the last window does not quit a program on macOS, and the icon in the Dock opens it again. A72 has to follow that.
- Notifications need a signed application **[D]**.

## Out of scope

Signing, automatic updates, a package store, arm64, 32-bit, macOS packages, a smaller Java runtime, a portable `.exe`, adding `dropf` to `PATH` on Windows.

## Where it is in the code

Lines refer to commit `12abe471`.

| Fact | Where |
|---|---|
| F20 poms copied by name | `release/Dockerfile.release.linux.x64:13-19` |
| F21 layout of an archive | `release/Dockerfile.release.linux.x64:35-56`, `README.md:225` |
| Pattern of the scripts | `release/release.windows.x64.sh:1-17` |
| F22 CI | `.github/workflows/ci-cd.yml:10-58` |
| F23 launchers | `release/unix/dropfd:15-27`, `release/unix/dropf:20-65`, `release/windows/dropfd.cmd:4-36`, `release/windows/dropf.cmd:4-80` |
| Variables of the launchers | `README.md:199-208` |
| `dropf daemon start` uses `bin/dropfd` | `dropfile-cli/src/main/java/com/evolution/dropfilecli/command/daemon/DaemonStartCommand.java:31-92` |
| Ports of the development instances | `development/README.md:7-19` |
| One jar in `target/` | `development/dev-daemon.sh:36-47`, `development/dev-daemon.cmd:21-32` |
| Link of the Linux archive installation | `release/portable/installer/linux/nano-install.sh:31-46` |
| Multicast switch | `dropfile-daemon/src/main/resources/application.properties:58` |

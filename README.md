<p align="center">
  <img src="docs/branding/venus-logo.png" alt="Venus" width="128">
</p>

# Venus

Venus is an in-game Minecraft server-management tool. A Fabric client mod provides the control panel, while a Paper plugin or the same Fabric mod on a dedicated server exposes server features over Minecraft plugin messaging channels. Venus does not open an additional network port.

## Features

Press `F6` in game to open the panel. `Shift+F6` opens the factory recovery profile, in case a customised layout gets in the way.

| Page | What it does |
| --- | --- |
| Dashboard | Server status, TPS / MSPT, memory, player count, uptime, online players, active transfers and a live console feed. |
| Players | All, online, offline, whitelisted, operator and banned players, player details, and actions such as whitelist, op and ban. Tabs manage the whitelist (with its on/off switch), operators, and player and IP bans. |
| Files | Browse configured server file roots, edit text files, upload and download, copy, move, zip and unzip, and search by name or inside files. Approved clients can add and remove roots from the panel. |
| Plugins / Mods | Search Modrinth and install, update or remove plugins or mods. On Paper, Hangar is a second source. Changes take effect after a restart. |
| Console | Live: the server log with stack traces, console commands and command history. Chat: player chat, joins, leaves, deaths and broadcasts, with a box to say something to everyone. Logs: the server's log files and crash reports, read-only, with search. |
| Events | Rules that run commands, broadcasts, webhooks, backups, profiles or Minekt scripts on a schedule or when something happens. Includes a block editor for rules. |
| Backups | Zip the worlds and configs picked in the panel, keep the last few, and pin backups to keep. A backup can be restored at the next server restart. |
| Activity | A log of what happened in the console, the files and the player list. |
| Profiler | Start and stop [spark](https://spark.lucko.me/) profiles and open their results. |
| Access | Approve, deny and trust pending client keys and see the session status. |
| Server Settings | A form for `server.properties`, plus config forms for installed plugins and mods. |
| Venus | Client-side settings: UI profile, themes, fonts, effects and a Venus-only GUI scale. |

While connected, typing `$ <command>` in chat sends the command to the server console instead of the chat.

Client and server authenticate with Ed25519 keys. The client asks before it trusts a server's key the first time, and warns loudly if a trusted server's key ever changes; the server only accepts client keys that an operator has approved.

## Modules

| Module | Purpose |
| --- | --- |
| `common` | Shared authentication helpers, packet DTOs, channel names and file-transfer limits. |
| `backend` | Platform-neutral server runtime for sessions, stats, console, logs, players, files, addons, events, backups and the profiler. |
| `plugin` | Paper server adapter and the `/venus` administration command. |
| `mod` | Fabric client mod (the panel) and Fabric dedicated-server adapter. Bundles `common` and `backend`. |

The Paper plugin and the Fabric server entrypoint share the same `backend` code. Install one server adapter per server, not both.

## Requirements

- Java 25 or newer
- Minecraft 26.3
- For Paper servers: Paper 26.3
- For Fabric (client and server): Fabric Loader 0.19.5 or newer, Fabric API, and Fabric Language Kotlin 1.13.0 or newer
- Optional: [spark](https://spark.lucko.me/) for the Profiler page (built into Paper, a separate mod on Fabric)
- Optional, Fabric servers only: [Minekt](https://github.com/ilgax/Minekt) for the Events "Run Minekt script" action

## Build

The project uses Gradle 9.7.1 through the wrapper, Kotlin 2.3.21, and official Mojang mappings for the Fabric module. Builds need JDK 25.

From the repository root:

```powershell
.\gradlew.bat assemble
```

On Linux or macOS, use `./gradlew` instead. To run the tests and lint as well:

```powershell
.\gradlew.bat build
.\gradlew.bat :common:test :backend:test :plugin:test :mod:test
.\gradlew.bat :common:ktlintCheck :backend:ktlintCheck :plugin:ktlintCheck :mod:ktlintCheck
```

The jars are written to:

```text
plugin/build/libs/venus-plugin-<version>.jar
mod/build/libs/venus-mod-<version>.jar
```

Pushing a `v*` tag builds both jars and attaches them to a GitHub release.

## Installation

### Client

1. Install Fabric Loader, Fabric API and Fabric Language Kotlin for Minecraft 26.3.
2. Copy `venus-mod-<version>.jar` into the client's `mods/` folder.
3. Join a server that runs Venus and press `F6`.

### Paper server

1. Copy `venus-plugin-<version>.jar` into the server's `plugins/` folder.
2. Start or restart the server. The config is created at `plugins/Venus/config.yml`.

### Fabric server

1. Install Fabric Loader, Fabric API and Fabric Language Kotlin on the server.
2. Copy the same `venus-mod-<version>.jar` into the server's `mods/` folder. It contains both the client and the dedicated-server entrypoints.
3. Start or restart the server. The config is created at `config/venus/config.yml`.

## First connection

Venus generates its keys on first start:

| Side | Location |
| --- | --- |
| Paper server | `plugins/Venus/keys/` |
| Fabric server | `config/venus/keys/` |
| Client | `.minecraft/config/venus/` (known server keys in `servers/`) |

The first time a client connects, the Venus panel shows the server's key fingerprint and asks whether to trust it; compare it with `venus key` on the server. The client's own key is then pending until an operator approves it from the server console:

```text
venus allow                         approve the next pending key
venus deny                          deny the next pending key
venus list                          list authorized keys
venus revoke <SHA256:fingerprint>   remove an authorized key
venus reload                        reload config.yml
venus key                           show this server's key fingerprint
```

On Paper, run these as `/venus ...`. Approved keys are stored in `keys/authorized_keys.txt`; when each was approved and last used is kept beside it in `keys/authorized_keys_info.json`. The panel's Access page lists them and can revoke any but the last one. `max_users` in `config.yml` limits how many client keys the server keeps approved. It counts stored keys, not people online at once: a key keeps its place until you revoke it.

## Configuration

`config.yml` holds the server-side settings. The defaults:

```yaml
max_users: 1
auth_timeout_seconds: 60

files:
  reserved_free_bytes: 1073741824
  max_concurrent_transfers: 2
  idle_timeout_seconds: 30
  client_setup: true
  roots: {}

addons:
  install: true

events:
  webhooks: {}

backups:
  directory: backups
```

- **File roots.** File access is off until at least one named root exists. Roots can be added from the Files page, or here (set `client_setup: false` to allow that only here). Keep roots narrow:

  ```yaml
  files:
    roots:
      configs:
        label: Server Config
        path: config
        mode: read_write   # or read_only
  ```

- **Addons.** Set `addons.install: false` to allow browsing Modrinth and Hangar without installing.
- **Webhooks.** Named under `events.webhooks`, so their URLs never reach the panel. A Discord webhook URL gets a Discord message; any other URL gets a JSON POST.
- **Backups.** `backups.directory` is relative to the server folder or absolute. Files shows it read-only as Backups.
- **Restoring.** Restore on the Backups page makes a safety backup, then restores at the next server start, before the worlds load. Venus never restarts the server itself. World folders are replaced whole; other files are overwritten and nothing else is removed. Jars, logs and Venus's data folder are never restored. What was replaced stays in `.venus-restore/` in the server folder until the next restore. Don't remove Venus between asking and restarting.

Event rules, backup settings and recent profiles are stored as `events.json`, `backups.json` and `profiles.json` next to `config.yml`.

## Local deployment

Create an ignored `gradle-local.properties` in the repository root to copy built jars into local game and server folders:

```properties
venus.deploy.modDir=C:\\Users\\you\\AppData\\Roaming\\PrismLauncher\\instances\\Venus\\minecraft\\mods
venus.deploy.pluginDir=C:\\Users\\you\\Documents\\VenusTestServer\\plugins
venus.deploy.fabricServerModDir=C:\\Users\\you\\Documents\\VenusFabricServer\\mods
```

Each target is optional. The deploy tasks run after the plugin and mod jars are built and replace older Venus jars in those folders.

## Protocol

Runtime communication uses JSON packets with a mandatory `type` field over these channels:

| Channel | Role |
| --- | --- |
| `venus:hello` | Client announces Venus support. |
| `venus:key` | Exchanges public keys. |
| `venus:auth` | Challenge-response authentication handshake. |
| `venus:ready` | Marks an authenticated session as ready. |
| `venus:cmd` | Client requests. |
| `venus:data` | Server responses, stats, logs and pushed updates. |
| `venus:transfer` | File-transfer packets. |
| `venus:error` | Protocol and authorization errors. |

Everything travels over the Minecraft connection; Venus does not need a separate HTTP, TCP or WebSocket service.

## License

Venus is licensed under the [GNU Affero General Public License v3.0 or later](LICENSE).

Source and issues: [github.com/ilgax/venus](https://github.com/ilgax/venus).

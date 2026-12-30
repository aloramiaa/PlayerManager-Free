<div align="center">

# PlayerManager-Free

**A self-hosted player management panel for Paper 26.3 servers — built by [aloramia](https://github.com/aloramiaa).**

[![Paper](https://img.shields.io/badge/Paper-26.3-4b9cdb?style=flat-square)](https://papermc.io/)
[![Java](https://img.shields.io/badge/Java-25-f89820?style=flat-square)](https://adoptium.net/)
[![Version](https://img.shields.io/badge/version-1.0.0-7c7cf6?style=flat-square)](https://github.com/aloramiaa/PlayerManager-Free/releases)

</div>

PlayerManager-Free runs inside your Paper server and serves a private web panel from the plugin jar itself. No Node build step, no external CDN, no telemetry, and no `.dat` file editing — staff tools go through the Paper API so the server stays aware of every change.

PlayerManager-Free is a complete player management solution for Paper 26.3 servers. It covers secure panel access, a full moderation workflow, player actions that work immediately or queue for offline players, an inventory editor with 3D skin preview, player statistics with leaderboards, staff account management, live chat and console monitoring, player reports with Discord alerts, and a mobile-friendly layout.

---

## Contents

- [Features](#features)
- [Requirements](#requirements)
- [Installation](#installation)
- [Permissions](#permissions)
- [Configuration](#configuration)
- [Player actions and backups](#player-actions-and-backups)
- [Inventory](#inventory)
- [Stats and leaderboards](#stats-and-leaderboards)
- [Data and storage](#data-and-storage)
- [HTTP API at a glance](#http-api-at-a-glance)
- [Building from source](#building-from-source)
- [Local test server](#local-test-server)
- [Security](#security)
- [Roadmap](#roadmap)

## Features

### Panel and player directory

- First-run owner setup guarded by a one-time code printed in the server console
- Panel accounts are separate from Minecraft accounts: PBKDF2 password hashing, hashed session tokens, `HttpOnly` / `SameSite=Strict` cookies and CSRF protection
- Server overview with Paper build, Minecraft version, TPS, uptime, online count and peak players
- Searchable player directory with All, Online, Offline, Banned, Whitelisted and Operators filters
- Player profiles with head, name, UUID, status, flags, ping, playtime, first seen and last seen
- Skin lookup and on-disk caching in online mode, with generated placeholder heads when no skin is available
- Live updates over Server-Sent Events when players join or leave, with polling fallback
- Dark, responsive layout that works on desktop and phone

### Moderation

- Kick, warn, mute, temporary ban, permanent ban and IP ban — every action needs a reason
- Punishment history with `ACTIVE`, `EXPIRED` and `REVOKED` states on each profile
- Private staff notes per player
- Moderation overview page with active punishments and the full audit log
- Join enforcement for bans and IP bans, chat cancellation for mutes
- Operator and whitelist management, including an on/off switch for the server whitelist

### Player actions

- **Communication:** message
- **Position & state:** teleport to world spawn or coordinates, game mode, heal, feed, edit health / hunger / XP level
- **Items & effects:** give items with an icon-backed search picker, add potion effects, clear effects, clear inventory
- **Danger zone:** kill (online only) and wipe player data
- Online players are updated immediately; eligible offline actions are queued in request order and replayed one tick after they next join
- The profile panel shows a live vitals strip while the player is online and a "Queued for next join" list with cancel buttons while offline
- Wipe requires typing the player's name and writes a gzipped backup snapshot before changing anything

### Inventory

- Four tabs: main inventory (36 slots), armor (helmet, chestplate, leggings, boots), off-hand and ender chest (27 slots)
- Item icons and rich hover details: material, custom name, amount, durability, enchantments, stored enchantments, armor trim and shulker box contents
- Shulker box preview with all 27 nested slots and a contents count
- Item search and replace backed by the bundled icon index, including stack amounts
- Enchantment editing and armor trim editing through Paper data components, with server-side validation against the item type, enchantment ranges and available pattern/material pairs
- Online edits apply immediately on the Paper main thread; offline edits are queued in request order for the player's next join
- Last-seen inventory snapshots are captured on join, quit, after mutations and on plugin disable; offline views render the snapshot with a queued-change overlay. Snapshot data comes from the Paper API, never from `.dat` files
- 3D player model with the player's skin, slim/classic arm model support, idle rotation and pause/resume/reset controls; `skinview3d` and Three.js are bundled locally with their MIT license notices

### Stats and leaderboards

- Profile statistics: player kills, deaths, K/D ratio, mobs killed, distance travelled, blocks mined, items used and items picked up
- Current position (world, coordinates and facing) and world spawn location for the player's current world
- Completed advancements with title, description, frame type, icon and first-seen time; total and percentage completion
- Online profiles read live values from the Paper API on the main thread; offline profiles use the cached snapshot with a clear source badge
- Cached snapshots are refreshed on join, quit, after resets and wipe, and on the periodic heartbeat
- Reset statistics or reset advancements from the profile panel, with confirmation, audit entry and backup; offline resets queue and replay on the next join
- Leaderboards page with nine metrics, zero-value filtering, K/D tie-breaking, live values overlaid for online players and links back to profiles

### Staff management

- Create and manage staff accounts with separate panel logins
- Define custom roles with granular permission sets
- Assign roles to staff accounts and manage access
- Reset staff passwords and disable accounts
- Owner account always has full permissions and cannot be deleted

### Reports and Discord alerts

- In-game `/report <player> <reason>` command with cooldown
- Reports inbox with open/resolved/all filters
- Discord webhook alerts for new reports and bans
- Resolve reports from the panel with audit trail

### Live chat and console

- Real-time chat monitoring via Server-Sent Events
- Console command sender with permission gating
- Chat messages persisted to database for history
- Connection status indicator and polling fallback

## Requirements

| Requirement | Version |
| --- | --- |
| Server | Paper **26.3** (tested with build `278-stable`) |
| Java | **25** |
| Panel port | One free TCP port (`8080` by default) |
| Panel access | Local by default (`127.0.0.1`) |

## Installation

1. Build the plugin jar with `./gradlew build`, or grab a release jar from the releases page. The artifact is `build/libs/PlayerManager-Free-<version>.jar`.
2. Copy the jar into your server's `plugins/` directory.
3. Start the server once. The console prints the panel URL and a first-run setup code:

   ```text
   [PlayerManager-Free]  PlayerManager-Free 1.0.0 by aloramia
   [PlayerManager-Free]  Panel: http://localhost:8080
   [PlayerManager-Free]  First-run setup code: XXXXX-XXXXX
   ```

4. Open the panel, enter the setup code, and create the owner account. The code stops working once an owner exists.
5. The plugin creates `plugins/PlayerManager-Free/config.yml`, `data.db`, a `skins/` cache directory and a `backups/` directory for player snapshot backups. Adjust `config.yml` and restart if needed.

If you miss the setup code, run `/playermanager code` from the server console to show it again.

## Permissions

### Commands

| Command | Who can run it | Description |
| --- | --- | --- |
| `/playermanager` | Players with `playermanager.admin`, and the console | Shows the panel URL |
| `/playermanager code` | Server console only | Shows the first-run setup code while setup is still open |

`playermanager.admin` is an operator-level permission; ops and the console have it by default.

### Moderation permissions

Every endpoint checks its permission on the server regardless of what the panel shows. The owner account has `*`; finer-grained staff management arrives in a later release.

| Permission | Allows |
| --- | --- |
| `playermanager.moderation.kick` | Kicking online players |
| `playermanager.moderation.warn` | Issuing and revoking warnings |
| `playermanager.moderation.mute` | Muting, unmuting and revoking mutes |
| `playermanager.moderation.ban` | Permanent and temporary bans |
| `playermanager.moderation.ipban` | IP bans |
| `playermanager.moderation.pardon` | Pardoning and revoking bans |
| `playermanager.moderation.op` | Granting and removing operator |
| `playermanager.moderation.whitelist` | Whitelist membership and the server whitelist switch |
| `playermanager.moderation.notes` | Adding and deleting staff notes |

### Action permissions

| Permission | Allows |
| --- | --- |
| `playermanager.actions.message` | Sending a message to a player |
| `playermanager.actions.teleport` | Teleporting to a world spawn or coordinates |
| `playermanager.actions.gamemode` | Changing game mode |
| `playermanager.actions.kill` | Killing an online player |
| `playermanager.actions.heal` | Restoring health and clearing fire |
| `playermanager.actions.feed` | Restoring hunger and saturation |
| `playermanager.actions.give` | Giving items |
| `playermanager.actions.effects` | Adding and clearing potion effects |
| `playermanager.actions.vitals` | Editing health, hunger and XP level |
| `playermanager.actions.inventory` | Clearing a player's inventory |
| `playermanager.actions.wipe` | Wiping player data |
| `playermanager.actions.stats.reset` | Resetting all Paper statistics for a player |
| `playermanager.actions.advancements.reset` | Revoking all completed advancements for a player |

### Inventory permissions

| Permission | Allows |
| --- | --- |
| `playermanager.inventory.view` | Viewing inventory tabs, snapshots, hover details and the 3D skin model |
| `playermanager.inventory.edit` | Setting and clearing slots, clearing tabs, editing enchantments and trims, and replacing items |

### Stats permissions

| Permission | Allows |
| --- | --- |
| `playermanager.stats.view` | Viewing player statistics, positions, advancement history and leaderboards |

### Staff and extras permissions

| Permission | Allows |
| --- | --- |
| `playermanager.staff.manage` | Creating and managing staff accounts and roles |
| `playermanager.console` | Sending commands from the panel console |
| `playermanager.report` | Using the `/report` command in-game |

## Configuration

`plugins/PlayerManager-Free/config.yml`:

```yaml
web:
  bind: "127.0.0.1"
  port: 8080
  session-hours: 12
  secure-cookies: false
  public-url: ""

skins:
  enabled: true
  cache-hours: 24

playtime-checkpoint-seconds: 60

discord:
  enabled: false
  webhook-url: ""

chat:
  log-limit: 200

console:
  enabled: true
```

| Key | Default | Notes |
| --- | --- | --- |
| `web.bind` | `127.0.0.1` | Keep on loopback and use a reverse proxy for remote access. |
| `web.port` | `8080` | Panel listen port. |
| `web.session-hours` | `12` | Lifetime of a panel login. |
| `web.secure-cookies` | `false` | Set to `true` when the panel is served over HTTPS. |
| `web.public-url` | `""` | Optional external URL shown in the console. |
| `skins.enabled` | `true` | Fetch and cache player skins. |
| `skins.cache-hours` | `24` | How long a cached skin is reused before refreshing. |
| `playtime-checkpoint-seconds` | `60` | How often playtime is checkpointed and online statistics snapshots are refreshed while players are online. |
| `discord.enabled` | `false` | Send Discord webhook alerts for bans and reports. |
| `discord.webhook-url` | `""` | Discord webhook URL for alerts. |
| `chat.log-limit` | `200` | Maximum number of chat messages to keep in the live buffer (50-1000). |
| `console.enabled` | `true` | Allow sending commands from the panel console. |

### HTTPS and reverse proxy

The panel speaks plain HTTP and is meant to stay bound to `127.0.0.1`. If you expose it remotely, put it behind a reverse proxy with TLS, enable `web.secure-cookies`, and forward to `http://127.0.0.1:8080`.

The live stream (`/api/events`) uses Server-Sent Events, so disable proxy buffering for it:

```nginx
location / {
    proxy_pass http://127.0.0.1:8080;
    proxy_http_version 1.1;
    proxy_buffering off;
    proxy_read_timeout 1h;
}
```

The plugin does not trust `X-Forwarded-For`; login rate limits apply to the proxy address unless you keep the panel local.

## Player actions and backups

- **Online actions** run on the Paper main thread immediately and return `200`. If the main thread does not answer within 10 seconds the request fails with `503` rather than hanging.
- **Offline actions** are validated at request time, stored in `pending_actions` and return `202` with a pending ID. They replay in request order one tick after the player joins. Each row ends up `APPLIED` or `FAILED` with the error text so problems are visible later.
- **Kill** requires the player to be online. Every other action — including teleport, give, effects, vitals, clear inventory, wipe, reset stats and reset advancements — can be queued for an offline player.
- **Wipe player data** is an API-level reset, not a `.dat` deletion:

  - respawns the player if they are dead and closes open menus
  - clears inventory, armor, off-hand, ender chest, potion effects, fire and fall distance
  - resets XP level/progress/total, hunger/saturation/exhaustion, health, statistics and advancements
  - returns the player to the overworld spawn
  - keeps the account, punishments, staff notes, whitelist and operator status

  The panel requires typing the player's name before the wipe can be submitted.

- **Reset statistics** zeroes every Paper statistic through `Player.setStatistic` (including kills, deaths, distance, blocks, mobs, items and all other statistics), refreshes the cached snapshot and leaves advancements and the inventory untouched.
- **Reset advancements** revokes every awarded advancement criterion through the Paper API, clears the cached advancement history and leaves stats and the inventory untouched. Both reset actions use the standard action pipeline, write `action.stats.reset` / `action.advancements.reset` audit entries, create a backup first and queue for offline players (shown as queued notices on the profile until replayed).
- **Inventory edits** follow the same online/offline split: `200` when applied live, `202` with a pending ID when queued for the next join. The queued action names are `inventory.slot.set`, `inventory.slot.clear`, `inventory.tab.clear`, `inventory.enchant`, `inventory.trim` and `inventory.replace`, alongside `inventory.clear`.
- **Backups** are written immediately before a wipe, stats reset or advancements reset changes anything. Online actions create the backup row at request time; offline actions create a placeholder backup row now and attach the snapshot on join before the action runs. Snapshots are versioned gzipped JSON under `plugins/PlayerManager-Free/backups/` containing location, game mode, vitals, inventory and ender chest slots (Base64-encoded `ItemStack` data), active effects, statistics and completed advancements. Cancelling a queued backup-bearing action cancels its placeholder backup.
- **Validation limits:** messages 1–500 characters; teleport X/Z within ±30,000,000 and Y within −2048..2048; give amounts 1–2,304 (overflow drops at the player's feet); effect durations 1–604,800 seconds and amplifiers 0–255 (shown as levels 1–256); health 1–20, hunger 0–20, XP level 0–100,000.

## Data and storage

Everything lives in `plugins/PlayerManager-Free/`; nothing is written outside the plugin's data folder.

| Path / table | Purpose |
| --- | --- |
| `config.yml` | Plugin configuration |
| `data.db` | SQLite database in WAL mode, migrated automatically on startup |
| `skins/` | Cached player skin textures |
| `backups/` | Gzipped player snapshots taken before wipes and reset actions |

- **Players and sessions:** known players, first/last seen, playtime and join history are tracked in SQLite; playtime is checkpointed periodically and on quit/shutdown.
- **Punishments:** stored in the database and used as the source of truth for temporary expiry. Bans are also written to Paper's profile ban list so vanilla tooling sees them. IP bans match only addresses this plugin actually observed for a player.
- **Audit log:** every moderation and player action is recorded with actor, target and detail; the log is append-only and browsable from the moderation page.
- **Queued actions and backups:** `pending_actions` stores queued offline actions and their outcome; `backups` indexes snapshot files and their status (`queued`, `ready`, `failed`, `cancelled`).
- **Inventory snapshots:** `inventory_snapshots` stores the last Paper-serialized inventory/armor/off-hand/ender-chest contents for each known player, updated on join, quit, inventory mutations and plugin disable. Offline edits are shown as an overlay on top of that snapshot until the player joins and the queue replays.
- **Statistics snapshots:** `player_stats` stores each player's last captured position, spawn, location and counters, and `player_advancements` stores completed advancement metadata with first-seen timestamps. Both are written from the Paper API on join, quit, resets/wipe and the periodic heartbeat. Leaderboards read cached rows with live values overlaid for online players; offline profiles read only the cache.
- **Bundled web assets:** the panel is served entirely from the jar. `skinview3d` 3.4.2 (which bundles Three.js 0.188.0) is vendored under `src/main/resources/web/assets/vendor/` with its `LICENSE-skinview3d.txt` and `LICENSE-three.txt` notices; the panel loads it via `<script src="/assets/vendor/skinview3d.bundle.js">` and makes no external requests.

## HTTP API at a glance

The panel is backed by a JSON API on the same port. Authentication uses the `pm_session` cookie; every mutating request must send the session's `X-CSRF-Token` header.

| Area | Endpoints |
| --- | --- |
| Session | `GET /api/session`, `POST /api/setup`, `POST /api/login`, `POST /api/logout` |
| Server | `GET /api/server/status`, `PUT /api/server/whitelist` |
| Players | `GET /api/players`, `GET /api/players/{uuid}`, `GET /api/players/{uuid}/head`, `GET /api/players/{uuid}/skin`, `GET /api/players/{uuid}/stats` |
| Moderation | kick, warn, mute, ban, ipban, pardon, operator, whitelist, notes, punishment revoke, `GET /api/moderation/active`, `GET /api/audit` |
| Player actions | `GET /api/players/{uuid}/actions` plus `message`, `teleport`, `gamemode`, `kill`, `heal`, `feed`, `give`, `effects`, `vitals`, `inventory/clear`, `wipe`, `stats/reset`, `advancements/reset` and `DELETE /api/actions/pending/{id}` |
| Inventory | `GET /api/players/{uuid}/inventory`; `PUT` / `DELETE /api/players/{uuid}/inventory/{tab}/{slot}`; `POST /api/players/{uuid}/inventory/{tab}/clear`; `POST /api/players/{uuid}/inventory/{tab}/{slot}/enchantments`; `POST /api/players/{uuid}/inventory/{tab}/{slot}/trim`; `POST /api/players/{uuid}/inventory/replace` |
| Stats | `GET /api/players/{uuid}/stats`, `GET /api/stats/leaderboards?metric=...&limit=...` |
| Staff | `GET/POST /api/staff`, `PUT/DELETE /api/staff/{id}`, `POST /api/staff/{id}/password`, `GET/POST /api/staff/roles`, `PUT/DELETE /api/staff/roles/{id}` |
| Reports | `GET /api/reports`, `POST /api/reports/{id}/resolve` |
| Live | `GET /api/live/chat`, `POST /api/live/console` |
| Live events | `GET /api/events` (Server-Sent Events) |

Action requests return `{ queued, action, summary, pendingId?, backupId? }` — `202` when queued for an offline player, `200` when applied immediately. Errors use `{ error: { code, message } }` with matching HTTP statuses (`400`, `401`, `403`, `404`, `409`, `429`, `5xx`).

## Building from source

Requirements: **Java 25**. The Gradle wrapper downloads the rest.

```bash
./gradlew build        # compile, run tests and build build/libs/PlayerManager-Free-<version>.jar
./gradlew test         # unit tests only
./gradlew shadowJar    # build only the plugin jar
```

Project layout:

- `src/main/java/dev/aloramia/playermanager/` — plugin services, HTTP server, auth, player directory, skins, moderation, actions, inventory and stats
- `src/main/resources/web/` — plain ES modules, CSS, local font, favicon and vendored `skinview3d`/Three.js bundle
- `src/main/resources/db/migrations/` — versioned SQLite migrations
- `src/test/java/` — JUnit 5 tests for hashing, sessions, setup codes, rate limits, migrations, skin logic, moderation, action rules/queue/backups, inventory rules/snapshots and stats rules/snapshots
- `icon-exports-x32/` — 1,920 item icons packaged into the jar with a generated index
- `scripts/test-server.sh` — local Paper 26.3 test server helper

## Local test server

A disposable Paper server lives in the git-ignored `.server/` directory:

```bash
scripts/test-server.sh prepare   # download Paper 26.3 build 278 and install the current jar
scripts/test-server.sh run       # prepare, then start the server in the foreground
```

By default the panel listens on `http://127.0.0.1:18080` and the game on port `25575`. `PANEL_PORT`, `GAME_PORT` and `MEMORY` override the defaults. The script runs offline mode and is not meant for production.

## Security

- There is no default panel account; the first owner can only be created with the one-time console setup code.
- Sessions use a random token in an `HttpOnly`, `SameSite=Strict` cookie; only the token hash is stored in the database.
- State-changing requests require the `X-CSRF-Token` header, and the panel is served with a strict Content Security Policy and no inline scripts. The 3D skin viewer runs from the locally bundled `skinview3d` file, with no CDN or third-party requests.
- Login and setup attempts are rate-limited.
- Permissions are enforced server-side on every endpoint; hiding a button in the UI is only cosmetic.
- Keep `web.bind` on `127.0.0.1` and terminate TLS at a reverse proxy for remote access.

## Roadmap

| Release | Focus |
| --- | --- |
| `v0.1.0` | Panel foundation: setup, auth, server status, player directory and profiles |
| `v0.2.0` | Moderation: punishments, notes, audit log, enforcement, operator and whitelist management |
| `v0.3.0` | Player actions: online apply, offline queue, effects, vitals and wipe backups |
| `v0.4.0` | Inventory editing: inventory/armor/off-hand/ender chest, item search and hover details, shulker previews, 3D player model |
| `v0.5.0` | Stats: position, world, kills/deaths/KDR, distance, blocks mined, mobs killed, advancements and leaderboards |
| `v1.0.0` | Extras: live chat and console, staff accounts and roles, Discord alerts, `/report` command and reports inbox |

---

Built by **aloramia**. Issues and feature requests are welcome on [GitHub](https://github.com/aloramiaa/PlayerManager-Free/issues).

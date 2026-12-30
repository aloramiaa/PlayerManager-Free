<p align="center">
  <img src="assets/banner.webp" alt="PlayerManager-Free — Manage your server. Not your .dat files." width="100%">
</p>

<p align="center">
  <a href="https://github.com/aloramiaa/PlayerManager-Free/releases"><img src="https://img.shields.io/github/v/release/aloramiaa/PlayerManager-Free?style=flat-square&color=ff6b35&label=release" alt="Latest release"></a>
  <a href="https://github.com/aloramiaa/PlayerManager-Free/releases"><img src="https://img.shields.io/github/downloads/aloramiaa/PlayerManager-Free/total?style=flat-square&color=3ddc97&label=downloads" alt="Downloads"></a>
  <a href="https://papermc.io/"><img src="https://img.shields.io/badge/Paper-26.3-4b9cdb?style=flat-square" alt="Paper 26.3"></a>
  <a href="https://adoptium.net/"><img src="https://img.shields.io/badge/Java-25-f89820?style=flat-square" alt="Java 25"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/aloramiaa/PlayerManager-Free?style=flat-square&color=blue" alt="MIT License"></a>
  <a href="https://github.com/aloramiaa/PlayerManager-Free"><img src="https://img.shields.io/github/stars/aloramiaa/PlayerManager-Free?style=flat-square&color=fbbf24" alt="GitHub stars"></a>
</p>

<h3 align="center">A complete, self-hosted player management panel for Paper 26.3 — in one plugin jar.</h3>

<p align="center">
  Moderation · Player actions · Inventory editor · Statistics &amp; leaderboards · Staff roles · Live chat &amp; console · Reports · Discord alerts
</p>

<p align="center">
  <img src="assets/screenshots/overview.png" alt="PlayerManager-Free dashboard showing server status, TPS, uptime and online players" width="100%">
</p>

---

## Why PlayerManager-Free?

Most player management setups ask you to run a separate Node server, wire up a database, download a Spigot bridge, and hope nothing corrupts a player's `.dat` file along the way. **PlayerManager-Free** throws all of that out.

Drop one jar into `plugins/`, restart Paper, and you get a fast, private, mobile-friendly panel served straight from the plugin:

- **No Node build step, no CDN, no telemetry.** Plain ES modules, CSS and a locally bundled 3D skin viewer are packaged inside the jar.
- **No `.dat` editing, ever.** Every online change runs through the Paper API on the main thread. Offline edits are queued and replayed one tick after the player joins.
- **Safety built in.** Every admin action is audited, destructive actions write a gzipped backup first, and every endpoint enforces its permission on the server.
- **Real accounts.** First-run setup is guarded by a one-time console code; panel accounts are separate from Minecraft accounts, with PBKDF2 hashes, hashed session tokens, CSRF protection and rate-limited logins.
- **Actually complete.** From moderation and inventory editing to statistics, staff roles, live chat, console access, in-game reports and Discord alerts — v1.0.0 ships the whole toolkit.
- **Designed, not generated.** v1.1.0 rebuilds every screen on the Ember design system: warm graphite surfaces, an ember accent, grouped navigation, a live TPS chip in the topbar and a real mobile tab-bar experience.

> Looking for something lighter than a full Pterodactyl add-on or paid panel? That's the point. Self-host it, own your data, and keep everything in `plugins/PlayerManager-Free/`.

---

## Table of contents

- [Features at a glance](#features-at-a-glance)
- [Requirements](#requirements)
- [Installation](#installation)
- [Configuration](#configuration)
- [Commands &amp; permissions](#commands--permissions)
- [Player actions and backups](#player-actions-and-backups)
- [Inventory editor](#inventory-editor)
- [Statistics and leaderboards](#statistics-and-leaderboards)
- [Staff, reports, live chat &amp; console](#staff-reports-live-chat--console)
- [Data and storage](#data-and-storage)
- [HTTP API at a glance](#http-api-at-a-glance)
- [Building from source](#building-from-source)
- [Local test server](#local-test-server)
- [Security](#security)
- [Roadmap](#roadmap)
- [Credits](#credits)

---

## Features at a glance

| Area | What you get |
| --- | --- |
| **Dashboard** | Live TPS, uptime, Paper build, MC version, player slots, peak players and who's online right now |
| **Player directory** | Search + filters for All, Online, Offline, Banned, Whitelisted and Operators |
| **Profiles** | Head avatar, UUID, flags, ping, playtime, first/last seen, vitals, punishments, staff notes, queued actions |
| **Moderation** | Kick, warn, mute, temp ban, permanent ban, IP ban — with reasons, revocation, enforcement and a full audit log |
| **Player actions** | Message, teleport, game mode, heal, feed, edit vitals, give items, potion effects, clear inventory, kill and wipe |
| **Inventory editor** | 36-slot inventory, armor, off-hand, ender chest, item search &amp; replace, enchantments, armor trims, shulker previews and a 3D skin model |
| **Statistics** | Kills, deaths, K/D, mobs, distance, blocks, items, current position, world spawn, advancements and nine leaderboards |
| **Staff accounts** | Custom roles with granular permissions, multiple staff logins, password resets and account disabling |
| **Reports** | In-game `/report <player> <reason>` with cooldown, a panel inbox with filters and one-click resolve |
| **Live monitoring** | Real-time chat via SSE, persisted chat history and a permission-gated console command sender |
| **Discord alerts** | Optional webhook notifications for new reports and bans |
| **Mobile &amp; accessibility** | Bottom tab bar navigation on phones, bottom-sheet dialogs, responsive layout, keyboard-friendly controls, ARIA labels and reduced-motion support |

---

## Requirements

| Requirement | Version |
| --- | --- |
| Server | **Paper 26.3** (built and tested against `26.3.build.278-stable`) |
| Java | **25** |
| Panel port | One free TCP port (`8080` by default) |
| Panel access | Loopback only by default (`127.0.0.1`) — put it behind a reverse proxy for remote access |

---

## Installation

1. **Download the jar** from the [latest release](https://github.com/aloramiaa/PlayerManager-Free/releases), or build it yourself with `./gradlew build`.
2. Copy `PlayerManager-Free-<version>.jar` into your server's `plugins/` folder.
3. Start Paper once. The console prints the panel URL and a first-run setup code:

   ```text
   [PlayerManager-Free] ------------------------------------------------------------
   [PlayerManager-Free]  PlayerManager-Free 1.0.0 by aloramia
   [PlayerManager-Free]  Panel: http://localhost:8080
   [PlayerManager-Free]  First-run setup code: XXXXX-XXXXX
   [PlayerManager-Free] ------------------------------------------------------------
   ```

4. Open the panel, enter the setup code, and create your owner account. The code stops working once an owner exists.
5. The plugin creates everything it needs under `plugins/PlayerManager-Free/`: `config.yml`, `data.db`, `skins/` and `backups/`. Tweak `config.yml` and restart if needed.

> Missed the setup code? Run `/playermanager code` from the **server console** to show it again while setup is still open.

---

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
| `web.public-url` | `""` | Optional external URL shown in the console and `/playermanager`. |
| `skins.enabled` | `true` | Fetch and cache player skins. |
| `skins.cache-hours` | `24` | How long a cached skin is reused before refreshing. |
| `playtime-checkpoint-seconds` | `60` | How often playtime is checkpointed and online stats/inventory snapshots refresh. |
| `discord.enabled` | `false` | Send Discord webhook alerts for new reports and bans. |
| `discord.webhook-url` | `""` | Discord webhook URL used when `discord.enabled` is `true`. |
| `chat.log-limit` | `200` | Maximum chat messages kept in history (50–1000); older rows are trimmed at startup. |
| `console.enabled` | `true` | Allow sending commands from the panel console. When `false` the panel hides the console and the server rejects every console command (permission still required when enabled). |

### Discord webhook alerts

1. In Discord, open **Server Settings → Integrations → Webhooks → New Webhook**.
2. Pick the channel and copy the webhook URL.
3. Set `discord.enabled: true` and paste the URL into `discord.webhook-url`.
4. Restart the server.

New `/report` submissions and new bans are announced in your Discord channel. The webhook is entirely optional — skip it and everything else works fine.

### HTTPS and reverse proxy

The panel speaks plain HTTP and is meant to stay bound to `127.0.0.1`. To expose it remotely, terminate TLS at a reverse proxy, set `web.secure-cookies: true`, and forward to `http://127.0.0.1:8080`.

Because live updates use Server-Sent Events, disable proxy buffering for `/api/events`:

```nginx
location / {
    proxy_pass http://127.0.0.1:8080;
    proxy_http_version 1.1;
    proxy_set_header Host $host;
    proxy_buffering off;
    proxy_read_timeout 1h;
}
```

The plugin does not trust `X-Forwarded-For`; login rate limits apply to the proxy address unless you keep the panel local.

---

## Commands &amp; permissions

### Commands

| Command | Who can run it | Description |
| --- | --- | --- |
| `/playermanager` | Players with `playermanager.admin` and the console | Shows the panel URL |
| `/playermanager code` | Server console only | Shows the first-run setup code while setup is still open |
| `/report <player> <reason>` | Players with `playermanager.report` (plus operators by default) | Files a report for staff with a 60-second cooldown and 1–500 character reason |

`playermanager.admin` is an operator-level permission; ops and the console have it by default.

### Permissions

Every endpoint checks its permission on the server regardless of what the panel shows. The owner account has `*` and bypasses all checks. Non-owner staff accounts get their permissions from the role assigned in **Staff → Roles**.

**Moderation**

| Permission | Allows |
| --- | --- |
| `playermanager.moderation.view` | Viewing the moderation page, live chat, reports inbox and audit log |
| `playermanager.moderation.kick` | Kicking online players |
| `playermanager.moderation.warn` | Issuing and revoking warnings |
| `playermanager.moderation.mute` | Muting, unmuting and revoking mutes |
| `playermanager.moderation.ban` | Permanent and temporary bans |
| `playermanager.moderation.ipban` | IP bans |
| `playermanager.moderation.pardon` | Pardoning and revoking bans |
| `playermanager.moderation.op` | Granting and removing operator |
| `playermanager.moderation.whitelist` | Whitelist membership and the server whitelist switch |
| `playermanager.moderation.notes` | Adding and deleting staff notes |

**Player actions**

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

**Inventory, stats &amp; extras**

| Permission | Allows |
| --- | --- |
| `playermanager.inventory.view` | Viewing inventory tabs, snapshots, hover details and the 3D skin model |
| `playermanager.inventory.edit` | Setting and clearing slots, clearing tabs, editing enchantments and trims, replacing items |
| `playermanager.stats.view` | Viewing player statistics, positions, advancement history and leaderboards |
| `playermanager.staff.manage` | Creating and managing staff accounts and roles |
| `playermanager.console` | Sending commands from the panel console |
| `playermanager.report` | Using the `/report` command in-game |

---

## Player actions and backups

Every action goes through the same pipeline: **validate → permission check → run on Paper's main thread (10s timeout) → audit entry → backup where applicable**.

- **Online actions** apply immediately and return `200`. If the main thread does not answer within 10 seconds, the request fails with `503` instead of hanging.
- **Offline actions** are validated at request time, stored in `pending_actions`, and return `202` with a pending ID. They replay in request order one tick after the player next joins, and each row ends as `APPLIED` or `FAILED` with the error text. The profile shows queued actions with cancel buttons.
- **Validation limits:** messages 1–500 characters; teleport X/Z within ±30,000,000 and Y within −2048..2048; give amounts 1–2,304; effect durations 1–604,800 seconds and amplifiers 0–255; health 1–20, hunger 0–20, XP level 0–100,000.
- **Kill** requires the player to be online. Everything else — message, teleport, give, effects, vitals, clear inventory, wipe, reset stats and reset advancements — can be queued for an offline player.
- **Wipe player data** is an API-level reset, not a `.dat` deletion:
  - respawns the player if dead and closes open menus;
  - clears inventory, armor, off-hand, ender chest, potion effects, fire and fall distance;
  - resets XP, hunger, health, statistics and advancements;
  - returns the player to the overworld spawn;
  - keeps the account, punishments, notes, whitelist and operator status.
  - The panel makes you type the player's name before submitting.
- **Backups** are written immediately before a wipe, stats reset or advancements reset changes anything. Online actions write the backup at request time; offline actions create a placeholder row now and attach the snapshot when the player joins before replaying. Snapshots are versioned gzipped JSON in `plugins/PlayerManager-Free/backups/` containing location, game mode, vitals, inventory/ender chest (`ItemStack` data), active effects, statistics and completed advancements. Cancelling a queued backup-bearing action cancels its placeholder backup.
- **Stats resets** zero every Paper statistic through `Player.setStatistic` and leave advancements/inventory untouched. **Advancement resets** revoke every awarded criterion through the Paper API and leave stats/inventory untouched. Both create an audit entry and backup, and both work for offline players via the queue.

---

## Inventory editor

<p align="center">
  <img src="assets/screenshots/inventory.png" alt="Inventory editor with item grid, enchantment details and 3D skin preview" width="92%">
</p>

- Four tabs: **inventory** (36 slots), **armor** (helmet, chestplate, leggings, boots), **off-hand** and **ender chest** (27 slots).
- Item icons and rich hover details: material, custom name, amount, durability, enchantments, stored enchantments, armor trim and shulker box contents.
- Shulker box preview with all 27 nested slots and a contents count.
- Item search and replace backed by the bundled icon index (1,920 icons), including stack amounts.
- Enchantment editing and armor trim editing through Paper data components, with server-side validation against item type, enchantment ranges and available pattern/material pairs.
- Online edits apply immediately on the Paper main thread; offline edits queue in request order for the player's next join.
- Last-seen inventory snapshots are captured on join, quit, after mutations and on plugin disable. Offline views render the snapshot with a queued-change overlay — always from the Paper API, never from `.dat` files.
- 3D player model with the player's skin, slim/classic arm support, idle rotation and pause/reset controls. `skinview3d` and Three.js are bundled locally with their MIT notices.

---

## Statistics and leaderboards

<p align="center">
  <img src="assets/screenshots/stats-panel.png" alt="Player profile statistics panel with counters, location, world spawn and advancements" width="72%">
</p>

- **Profile statistics:** player kills, deaths, K/D ratio, mobs killed, distance travelled, blocks mined, items used and items picked up.
- **Position &amp; world:** current world, coordinates, facing and world spawn for the player's current world.
- **Advancements:** completed advancements with title, description, frame type, icon and first-seen time, plus total and percentage completion.
- **Live &amp; cached:** online profiles read live values from the Paper API on the main thread; offline profiles use the cached snapshot with a clear source badge. Snapshots refresh on join, quit, after resets/wipe and on the periodic heartbeat.
- **Leaderboards:** nine metrics, zero-value filtering, K/D tie-breaking, live values overlaid for online players, and links straight to profiles.

<p align="center">
  <img src="assets/screenshots/stats.png" alt="Leaderboards page with nine metrics and top players" width="100%">
</p>

- **Reset statistics** and **reset advancements** are available from the profile panel with confirmation, audit entry and backup; offline resets queue and replay on the next join.

---

## Staff, reports, live chat &amp; console

### Staff accounts &amp; roles

<p align="center">
  <img src="assets/screenshots/staff.png" alt="Staff management page with roles and staff accounts" width="100%">
</p>

- Create and manage multiple panel staff accounts with their own logins.
- Define custom roles with granular permission lists and assign them to accounts.
- Reset passwords, disable accounts and edit display names.
- The owner role and owner account are protected: they cannot be deleted, and the owner always keeps `*` permissions.
- Staff permission changes apply the next time the account signs in; existing sessions resolve permissions from the assigned role.

### Player reports &amp; Discord alerts

<p align="center">
  <img src="assets/screenshots/reports.png" alt="Reports inbox with open player reports and resolve buttons" width="100%">
</p>

- In-game `/report <player> <reason>` command with target validation, 60-second per-reporter cooldown and 1–500 character reasons.
- Reports inbox with **Open**, **Resolved** and **All** filters, pagination and one-click resolve.
- New reports and resolved reports stream into the panel over SSE.
- Optional Discord webhook alerts for new reports and bans (see [Configuration](#configuration)).

### Live chat &amp; console

<p align="center">
  <img src="assets/screenshots/live.png" alt="Live chat and console page with chat history and command sender" width="100%">
</p>

- Captures player chat from Paper's `AsyncChatEvent`, persists it to SQLite and pushes new messages to the panel over Server-Sent Events.
- Chat history reloads from the database, so restarting the server does not wipe what staff can see.
- Console command sender runs commands on the Paper main thread with a 10-second timeout, requires `playermanager.console`, and can be disabled with `console.enabled: false`.
- Live status pill shows the SSE connection state, with an automatic polling fallback if the EventSource drops.
- All panel pages, including chat and console, work on phones.

<div align="center">
  <img src="assets/screenshots/mobile-overview.png" alt="Mobile overview screen" width="34%">
  &nbsp;&nbsp;&nbsp;
  <img src="assets/screenshots/mobile-live.png" alt="Mobile live chat screen" width="34%">
</div>

---

## Data and storage

Everything lives in `plugins/PlayerManager-Free/`; nothing is written outside the plugin's data folder.

| Path / table | Purpose |
| --- | --- |
| `config.yml` | Plugin configuration |
| `data.db` | SQLite database in WAL mode, migrated automatically on startup |
| `skins/` | Cached player skin textures |
| `backups/` | Gzipped player snapshots taken before wipes and reset actions |

- **Players &amp; sessions:** known players, first/last seen, playtime and join history are tracked in SQLite; playtime is checkpointed periodically and on quit/shutdown.
- **Punishments:** stored in the database as the source of truth for temporary expiry. Bans are also written to Paper's profile ban list so vanilla tooling sees them. IP bans match only addresses this plugin actually observed for a player.
- **Audit log:** every moderation and player action is recorded with actor, target and detail. The log is append-only and browsable from the moderation page.
- **Queued actions &amp; backups:** `pending_actions` stores queued offline actions and their outcome; `backups` indexes snapshot files and status (`queued`, `ready`, `failed`, `cancelled`).
- **Inventory snapshots:** `inventory_snapshots` stores the last Paper-serialized inventory/armor/off-hand/ender-chest contents for each known player, updated on join, quit, inventory mutations and plugin disable.
- **Statistics snapshots:** `player_stats` stores each player's last captured position, spawn and counters; `player_advancements` stores completed advancement metadata with first-seen timestamps.
- **Chat, reports &amp; staff:** `chat_log` holds persisted chat messages, `reports` holds the report inbox, and `staff_roles` holds custom role permission lists. Migration 6 adds these tables automatically on first start.
- **Bundled web assets:** the panel is served entirely from the jar. `skinview3d` 3.4.2 (bundling Three.js 0.188.0) is vendored under `src/main/resources/web/assets/vendor/` with its license notices. The Inter font and its OFL license are bundled locally. The panel makes no external requests at runtime; only the optional Discord webhook sends outbound traffic.

---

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

---

## Building from source

Requirements: **Java 25**. The Gradle wrapper downloads everything else.

```bash
./gradlew build        # compile, run tests and build build/libs/PlayerManager-Free-<version>.jar
./gradlew test         # unit tests only
./gradlew shadowJar    # build only the plugin jar
```

Project layout:

- `src/main/java/dev/aloramia/playermanager/` — plugin services, HTTP server, auth, player directory, skins, moderation, actions, inventory, stats, staff, reports and live chat
- `src/main/resources/web/` — plain ES modules, CSS, local font, favicon and vendored `skinview3d`/Three.js bundle
- `src/main/resources/db/migrations/` — versioned SQLite migrations
- `src/test/java/` — JUnit 5 tests for hashing, sessions, setup codes, rate limits, migrations, skin logic, moderation, action rules/queue/backups, inventory rules/snapshots, stats rules/snapshots and permissions
- `icon-exports-x32/` — 1,920 item icons packaged into the jar with a generated index
- `scripts/test-server.sh` — local Paper 26.3 test server helper
- `assets/` — README banner and screenshots

---

## Local test server

A disposable Paper server lives in the git-ignored `.server/` directory:

```bash
scripts/test-server.sh prepare   # download Paper 26.3 build 278 and install the current jar
scripts/test-server.sh run       # prepare, then start the server in the foreground
```

By default the panel listens on `http://127.0.0.1:18080` and the game on port `25575`. `PANEL_PORT`, `GAME_PORT` and `MEMORY` override the defaults. The script runs offline mode and is not meant for production.

---

## Security

- There is no default panel account; the first owner can only be created with the one-time console setup code.
- Sessions use a random token in an `HttpOnly`, `SameSite=Strict` cookie; only the token hash is stored in the database.
- State-changing requests require the `X-CSRF-Token` header, and the panel is served with a strict Content Security Policy and no inline scripts. The 3D skin viewer runs from the locally bundled `skinview3d` file, with no CDN or third-party requests.
- Login and setup attempts are rate-limited.
- Passwords are hashed with PBKDF2; staff permission checks are enforced server-side on every endpoint. Hiding a button in the UI is purely cosmetic.
- Every online mutation runs on the Paper main thread with a 10-second timeout; destructive actions are audited and backed up first.
- Keep `web.bind` on `127.0.0.1` and terminate TLS at a reverse proxy for remote access.

---

## Roadmap

| Release | Focus |
| --- | --- |
| `v0.1.0` | Panel foundation: setup, auth, server status, player directory and profiles |
| `v0.2.0` | Moderation: punishments, notes, audit log, enforcement, operator and whitelist management |
| `v0.3.0` | Player actions: online apply, offline queue, effects, vitals and wipe backups |
| `v0.4.0` | Inventory editing: inventory/armor/off-hand/ender chest, item search and hover details, shulker previews, 3D player model |
| `v0.5.0` | Stats: position, world, kills/deaths/KDR, distance, blocks mined, mobs killed, advancements and leaderboards |
| `v1.0.0` | Extras: live chat and console, staff accounts and roles, Discord alerts, `/report` command, reports inbox and mobile polish |
| `v1.1.0` | **Ember design overhaul**: brand-new visual system, grouped navigation, breadcrumb topbar with live TPS, mobile bottom tab bar, bottom-sheet dialogs, refined tables, inventory, chat and dialogs |

Have an idea for `v1.2`? Open an issue on [GitHub](https://github.com/aloramiaa/PlayerManager-Free/issues).

---

## Credits

**Built by [aloramia](https://github.com/aloramiaa).**

Inspired by [Minecraft Player Manager on BuiltByBit](https://builtbybit.com/resources/minecraft-player-manager.128357/) — this project is an independent, free and open-source take on the same idea.

**AI was used in making this project and to save time:** Qwen 4 35B A3B and DeepSeek v4.1 Flash 1214 — proving even open-source models can build real things.

Thanks to the open-source projects that make this possible:

- [Paper](https://papermc.io/) and the Paper API
- [SQLite JDBC](https://github.com/xerial/sqlite-jdbc) and [Gson](https://github.com/google/gson)
- [skinview3d](https://github.com/bs-community/skinview3d) and [Three.js](https://threejs.org/) (MIT)
- [Inter](https://rsms.me/inter/) typeface (SIL Open Font License)
- Gradle, Shadow and JUnit 5

Licensed under the [MIT License](LICENSE).

<p align="center"><sub>PlayerManager-Free is not affiliated with or endorsed by Mojang, Microsoft, or PaperMC.</sub></p>

# PlayerManager-Free

A self-hosted player management panel for **Paper 26.3** servers, built by **aloramia**.

PlayerManager-Free runs inside your Paper server and serves a private web panel on `127.0.0.1` by default. It ships with its own frontend assets, icons and fonts, so the panel works without any external CDN or telemetry.

## Current features (v0.3.0)

- First-run owner setup guarded by a one-time code printed in the server console
- Panel accounts that are separate from Minecraft accounts, with PBKDF2 password hashing, hashed session tokens, `HttpOnly`/`SameSite=Strict` cookies and CSRF protection
- Server overview: Paper build, Minecraft version, TPS, online/peak counts and uptime
- Player directory with All, Online, Offline, Banned, Whitelisted and Operators filters
- Search by player name or UUID
- Player profiles with head, name, UUID, online status, flags, ping, playtime, first seen and last seen
- **Moderation**: kick, warn, mute, ban, temporary ban and IP ban with required reasons and optional durations
- **Punishment history and staff notes** on every player profile, plus a moderation overview page with active punishments and a full audit log
- **Enforcement**: join bans and IP bans block logins before the player loads, mutes cancel chat, and operator and whitelist membership can be managed from the panel
- **Player actions**: message, teleport, gamemode, kill, heal, feed, give items (with icon search), add/clear potion effects, edit health/hunger/XP, clear inventory and wipe player data
- Online players are updated immediately; eligible actions for offline players are queued and applied on their next join, with a visible queue and cancel buttons
- **Wipe protection**: typed player-name confirmation and an automatic gzipped backup snapshot under `backups/` before anything changes
- Live vitals strip on the profile (health, hunger, XP, gamemode, position and active effects)
- Skin lookup and on-disk caching in online mode, with a generated placeholder head when no skin is available
- Live updates over Server-Sent Events when players join or leave, with polling fallback
- Dark, responsive dashboard for desktop and mobile

Later releases add inventory editing, stats and extras (Discord alerts and `/report`).

## Requirements

- Paper **26.3** (tested with build `278-stable`)
- Java **25**
- A free TCP port for the panel (`8080` by default)

## Install

1. Build the plugin jar with `./gradlew build`, or use a release jar. The artifact is `build/libs/PlayerManager-Free-<version>.jar`.
2. Copy the jar into your server's `plugins/` directory.
3. Start the server once. The console prints the panel URL and a first-run setup code:

   ```
   [PlayerManager-Free]  PlayerManager-Free 0.3.0 by aloramia
   [PlayerManager-Free]  Panel: http://localhost:8080
   [PlayerManager-Free]  First-run setup code: XXXXX-XXXXX
   ```

4. Open the panel, enter the setup code, and create the owner account. The code stops working once the owner exists.
5. The plugin creates `plugins/PlayerManager-Free/config.yml`, `data.db`, a `skins/` cache directory and a `backups/` directory for wipe snapshots. Adjust `config.yml` and restart if needed.

If you miss the setup code, run `/playermanager code` from the server console to show it again.

## Commands and permissions

| Command | Who can run it | Description |
| --- | --- | --- |
| `/playermanager` | Players with `playermanager.admin`, and the console | Shows the panel URL |
| `/playermanager code` | Server console only | Shows the first-run setup code while setup is still open |

`playermanager.admin` is an operator-level permission (ops and the console have it by default).

### Moderation permissions

Every moderation endpoint checks its permission server-side, regardless of what the panel UI shows. The owner account has all of them; finer-grained staff roles arrive with the staff management release.

| Permission | Allows |
| --- | --- |
| `playermanager.moderation.kick` | Kicking online players |
| `playermanager.moderation.warn` | Warnings and revoking warnings |
| `playermanager.moderation.mute` | Muting, unmuting and revoking mutes |
| `playermanager.moderation.ban` | Bans and temporary bans |
| `playermanager.moderation.ipban` | IP bans |
| `playermanager.moderation.pardon` | Pardons and revoking bans |
| `playermanager.moderation.op` | Granting and removing operator |
| `playermanager.moderation.whitelist` | Whitelist membership and the server whitelist toggle |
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
| `playtime-checkpoint-seconds` | `60` | How often playtime is written to the database while players are online. |

### HTTPS and reverse proxy

The panel speaks plain HTTP and is meant to stay bound to `127.0.0.1`. If you expose it remotely, put it behind a reverse proxy with TLS, enable `web.secure-cookies`, and forward to `http://127.0.0.1:8080`.

The live event stream (`/api/events`) is Server-Sent Events. Disable proxy buffering for it, for example with nginx:

```nginx
location / {
    proxy_pass http://127.0.0.1:8080;
    proxy_http_version 1.1;
    proxy_buffering off;
    proxy_read_timeout 1h;
}
```

The plugin does not trust `X-Forwarded-For`, so login rate limits apply to the proxy's address unless you keep the panel local.

## How data is tracked

- **Peak players** is the highest concurrent player count seen since the plugin was installed. It is stored in `data.db` and survives restarts.
- **Playtime** is accumulated while players are online, checkpointed every `playtime-checkpoint-seconds` and saved on quit and shutdown.
- **First seen / last seen** come from Paper's player profiles on join and are synced from existing offline player data at startup.
- **Skins** are fetched from Mojang in online-mode servers and cached in `plugins/PlayerManager-Free/skins/`. Offline-mode servers use generated placeholder heads.
- **Punishments** are stored in `data.db` and are the source of truth for temporary expiry. Bans are also written to Paper's profile ban list so they stay visible to vanilla tooling, and IP bans are matched against the last address recorded for each player on join.
- **The audit log** records every moderation and player action with actor, target and detail. It is append-only and shown on the moderation page.
- **Queued actions** are stored in `data.db` (`pending_actions`) until the player's next join, then replayed in order and marked applied or failed.
- **Backups** are gzipped JSON snapshots in `plugins/PlayerManager-Free/backups/`, indexed in `data.db`. A queued wipe creates its placeholder index entry immediately and writes the snapshot just before the wipe runs on join.
- Everything lives in `plugins/PlayerManager-Free/`. Nothing is written outside the plugin's data folder.

## Moderation behaviour

- **Bans** are keyed by UUID, so renaming a banned account does not lift the ban. Temporary bans carry an expiry and stop blocking once it passes; the panel shows the remaining time.
- **IP bans** block any account connecting from an address the plugin has recorded for a banned player. They only affect addresses this plugin actually observed, not the server-wide ban list.
- **Mutes** cancel chat messages; muted players get a notice when the mute is applied and a reminder when they try to speak.
- **Kicks** require the player to be online and always carry a reason shown on the disconnect screen.
- Revoking or pardoning lifts the ban in both the plugin's records and Paper's ban list, and keeps the record in history marked as revoked.

## Player actions behaviour

- Actions for **online** players apply immediately on the Paper main thread. **Offline** actions are validated, show an "applies on next join" notice in the panel, and are queued in request order for the next time the player joins.
- **Kill** requires the player to be online. Every other action, including teleport, give, effects, vitals, clear inventory and wipe, can be queued for an offline player.
- **Wipe player data** clears the inventory, armor, off-hand, ender chest, potion effects and XP; resets health, hunger, statistics and advancements; and returns the player to the overworld spawn. It keeps the account, punishments, staff notes, whitelist and operator status. The panel requires typing the player's name before the wipe can be submitted.
- **Backups** are captured before a wipe changes anything, including for queued offline wipes (the snapshot is taken on join before the reset). Backup files live under `backups/` and the `backups` table tracks their status.
- **Give item** validates the item and caps the amount at 2,304. Items that do not fit in the inventory drop at the player's feet.
- **Potion effects** accept a duration of 1–604,800 seconds and a level shown 1-based in the panel (stored as amplifier 0-based).
- Limits and the full request/response shapes are documented in [`docs/ACTIONS.md`](docs/ACTIONS.md) and [`docs/API.md`](docs/API.md).

## Development

Requirements: Java 25. The Gradle wrapper downloads the rest.

```bash
./gradlew build        # compile, test, and build build/libs/PlayerManager-Free-<version>.jar
./gradlew test         # run unit tests
./gradlew shadowJar    # build only the plugin jar
```

Project layout:

- `src/main/java/dev/aloramia/playermanager/` — plugin services, HTTP server, auth, player directory, skins
- `src/main/resources/web/` — plain ES modules, CSS, local font and favicon
- `src/main/resources/db/migrations/` — versioned SQLite migrations
- `src/test/java/` — JUnit tests for hashing, sessions, setup codes, rate limits, migrations, skin logic, moderation and action rules/queue/backup data layers
- `docs/` — architecture, HTTP API, moderation and player action design notes
- `icon-exports-x32/` — 1,920 item icons packaged into the jar with a generated index
- `plan/` — feature specification and stage-by-stage build plan
- `scripts/test-server.sh` — local Paper 26.3 test server helper

A local Paper test server lives in the git-ignored `.server/` directory:

```bash
scripts/test-server.sh prepare   # download Paper 26.3 build 278 and install the current jar
scripts/test-server.sh run       # prepare, then start the server (panel on :18080, game on :25575)
```

`PANEL_PORT`, `GAME_PORT` and `MEMORY` can override the defaults. The local test server runs in offline mode and is not meant for production.

## Security notes

- The panel has no default account. The first account can only be created with the console setup code.
- Sessions use a random token stored in an `HttpOnly`, `SameSite=Strict` cookie. Only the token hash is kept in the database.
- State-changing requests require the `X-CSRF-Token` header. The panel UI is served with a strict Content Security Policy and no inline scripts.
- Login attempts and setup attempts are rate-limited.
- Keep `web.bind` on `127.0.0.1` and terminate TLS at a reverse proxy when remote access is needed.

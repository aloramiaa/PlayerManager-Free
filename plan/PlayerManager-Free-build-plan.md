# PlayerManager-Free Build Plan

Target: **Paper 26.3** only
Plugin name: **PlayerManager-Free**
Author: **aloramia**

This plan covers the full six-stage build described in `plan/player-manager-final-plan.md`.

## Inputs reviewed

- `plan/player-manager-final-plan.md`
- `inspo/` (all five reference images and `info`)
- `icon-exports-x32/`: 1,920 PNG files, 32x32 RGBA
  - 1,915 `minecraft__*` icons
  - 5 `fluid__*` icons
  - 303 variant icons (potions, enchanted books, paintings, goat horns, etc.)

## Target and stack

- **Server**: Paper 26.3, pinned to `io.papermc.paper:paper-api:26.3.build.278-stable`.
- **Java**: 25 toolchain.
- **Build**: Gradle 9.8 wrapper, Kotlin DSL, Shadow plugin for a single runnable jar.
- **Artifact**: `PlayerManager-Free-<version>.jar`.
- **Plugin identity**: `paper-plugin.yml` with name `PlayerManager-Free`, author `aloramia`, package `dev.aloramia.playermanager`.
- **Server internals**: none. No NMS, no reflection into Paper internals, no direct `.dat` editing. All server work uses the Paper API.
- **Backend**: JDK `HttpServer` on virtual threads, Server-Sent Events for live updates, SQLite via `sqlite-jdbc` with versioned SQL migrations, Gson. No large web framework.
- **Frontend**: plain ES modules and CSS served from the plugin jar. No CDN, no external fonts, no analytics or telemetry.
- **3D model**: locally bundled `skinview3d` and Three.js, with local skin images and license notices.
- **Icons**: `icon-exports-x32` stays where it is and is packaged into the jar by Gradle. A generated index selects variant icons where appropriate. Player heads and skins are fetched and cached by the plugin.
- **Branding**: dark indigo dashboard inspired by the look of the reference screenshots, with original branding, layout and copy. No copied logos, screenshots or text from the reference product.

## Architecture

### Backend

- **Web layer**: small router and handler classes around `HttpServer`, JSON responses, static asset serving with cache headers, SSE endpoint for live events.
- **Auth**: first-run owner account created with a one-time code printed to the server console. Accounts are separate from Minecraft accounts. PBKDF2 password hashing, hashed session tokens, `HttpOnly`/`SameSite` cookies, CSRF header, login throttling, security headers and strict same-origin handling. Bind address defaults to `127.0.0.1:8080`.
- **Authorization**: every endpoint checks permissions on the server. Hiding a button in the UI is never the security boundary.
- **Action pipeline**: every player mutation goes through one service that validates the request, checks permission, runs on the Paper main thread, writes an audit entry and captures an undo snapshot where applicable.
- **Threading**: web handlers never block the Paper main thread. Database writes are serialized; SQLite runs in WAL mode. Captures that need the Paper API happen on the main thread, persistence happens asynchronously.
- **Audit and backups**: audit log and snapshot plumbing begins in Stage 2 so all later actions are recorded automatically. The full management UI arrives in Stage 6.

### Storage

SQLite database at `plugins/PlayerManager-Free/data.db`, with tables for:

- accounts, roles and permissions, web sessions
- players/profiles, known IPs, playtime and session tracking
- punishments (ban, temp ban, IP ban, mute, warn), staff notes, reports
- audit log, backups, pending offline edits
- cached stats and completed advancements
- chat log and metadata (peak players, setup state)

Backups are stored as compressed files under `plugins/PlayerManager-Free/backups/` with metadata in the database.

## Feature stages

### Setup (before Stage 1)

- `git init`, `.gitignore`, README skeleton
- Gradle wrapper, build file, Shadow configuration, Java 25 toolchain
- base plugin class, `paper-plugin.yml`, config file
- migration runner, static asset pipeline, icon packaging and index generation
- local test-server script
- initial commit(s)

### Stage 1: Basics

- First-run setup, login, logout, session handling
- Server status card: version, online count, peak count (tracked since install)
- Player list with online, offline, banned, whitelisted and operator filters
- Player search by name and UUID
- Player profile: head, name, UUID, online status
- Ping, playtime, first seen and last seen
- Skin fetch and cache with offline fallback

Release tag: `v0.1.0`

### Stage 2: Moderation

- Kick, ban, temporary ban, IP ban, unban
- OP and de-OP
- Whitelist add/remove and on/off switch
- Mute (blocks public chat) and warn
- Punishment history with active, expired and revoked states
- Staff notes
- IP bans use the last IP recorded by this plugin for that player

Release tag: `v0.2.0`

### Stage 3: Player actions

- Message, teleport, gamemode, kill
- Heal and feed
- Give item
- Add and clear potion effects
- Edit health, hunger and XP
- Clear inventory
- Wipe player data
- Online actions apply immediately
- Eligible offline actions are queued and applied on the player's next join

Release tag: `v0.3.0` (first usable release)

### Stage 4: Inventory

- Tabs for inventory, armor, off hand and ender chest
- Item icons and hover details
- Shulker box content preview
- Item search and replace using the icon index
- Enchantment and armor trim editing via Paper's item data-component API
- 3D player model with skin, slim/classic model support and idle rotation
- Offline edits queued for the player's next join

Release tag: `v0.4.0`

### Stage 5: Stats

- Position, world and world spawn
- Kills, deaths and K/D
- Distance travelled
- Blocks mined, mobs killed, items used and items picked up
- Advancements
- Reset stats or advancements
- Leaderboards
- Cached snapshots refreshed on join, quit and periodic heartbeat; live online values read from the API where possible

Release tag: `v0.5.0`

### Stage 6: Extras

- Live chat and console via SSE, plus console command sender
- Full staff accounts, roles and permission editor
- Filterable audit log of every admin action
- Automatic backups and one-click undo for player edits, with retention settings
- Discord webhook alerts for bans and reports
- `/report <player> <reason>` command with cooldown, reports inbox and alerting
- Mobile-friendly layout and accessibility pass

Release tag: `v1.0.0`

## Defaults and limitations

- **Wipe player data** is an API-level reset, not `.dat` deletion: clear inventory, ender chest, effects and XP; reset health/hunger, stats and advancements; return to world spawn. Account, punishments, notes, whitelist and OP status are kept. Typing the player name is required and a backup is created first. Offline, it queues for next join.
- **Offline editing** is action-based (give, clear, restore snapshot, teleport, reset stats, etc.) with a visible "applies on next join" notice. Current offline inventory contents are not read from `.dat`.
- **Advancement and stat history** accumulates from the time the plugin is installed. Offline profiles show cached data plus whatever Paper exposes directly.
- **First-run setup** creates the owner account only. The account and role schema exists from Stage 1; staff management screens arrive in Stage 6.
- **Peak players** is the highest concurrent count seen since the plugin was installed.
- **Reports**: in-game `/report` command is included so Discord report alerts have a source.

## Testing and verification

Each stage must compile, pass tests, boot on a real Paper 26.3 test server and be checked in a browser before moving on.

- JUnit 5 tests for pure logic: password hashing, sessions, permission rules, validation, action handling, stat math, backups.
- Paper 26.3 test server (build 278) in a gitignored directory for plugin load and HTTP/API checks.
- Online-action smoke tests using a headless client where protocol tooling supports 26.3.
- Browser checks with Chromium/Playwright at desktop and phone widths.
- Test server and test data stay out of git.

## Git workflow

- Local repository initialized before implementation.
- `.gitignore` excludes build output, logs, test servers, runtime configs/databases and `inspo/` (reference-only third-party screenshots, left untouched on disk).
- `icon-exports-x32/` and the plan files are tracked.
- Roughly 4–8 focused commits per stage, each compiling and tested before the next.
- Normal commit messages, version tags at stage boundaries, no backdated timestamps and no single bulk commit.
- Commits use the existing git identity (`udhayanidhi-me`) unless a different repo-local identity is requested.
- Code stays pragmatic: small services and handlers, records for DTOs, minimal comments, no filler docs or generated-looking README badges.

## Definition of done

- All items in `plan/player-manager-final-plan.md` are implemented and verified.
- Final jar builds cleanly with `./gradlew build` and is tested on Paper 26.3.
- README covers install, first-run setup, reverse proxy/HTTPS, permissions, configuration and development.
- Working tree is clean and the final release is tagged `v1.0.0`.

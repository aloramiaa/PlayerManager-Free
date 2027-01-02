<p align="center">
  <img src="assets/banner.webp" alt="PlayerManager-Free — Manage your server. Not your .dat files." width="100%">
</p>

<p align="center">
  <a href="https://github.com/aloramiaa/PlayerManager-Free/releases"><img src="https://img.shields.io/github/v/release/aloramiaa/PlayerManager-Free?style=flat-square&color=ff6b35&label=release" alt="Latest release"></a>
  <a href="https://github.com/aloramiaa/PlayerManager-Free/releases"><img src="https://img.shields.io/github/downloads/aloramiaa/PlayerManager-Free/total?style=flat-square&color=3ddc97&label=downloads" alt="Downloads"></a>
  <a href="docs/INSTALLATION.md#requirements"><img src="https://img.shields.io/badge/Paper-1.20--26.4.1-4b9cdb?style=flat-square" alt="Paper 1.20 to 26.4.1"></a>
  <a href="docs/INSTALLATION.md#requirements"><img src="https://img.shields.io/badge/Java-17%2B-f89820&label=Java" alt="Java 17+"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/aloramiaa/PlayerManager-Free?style=flat-square&color=blue" alt="MIT License"></a>
</p>

<h3 align="center">Everything your Paper server's players need handled — moderation, inventories,<br>stats, chat, console and logs — in a single universal jar. No Node. No .dat edits. No telemetry.</h3>

<p align="center">
  <a href="docs/INSTALLATION.md"><b>Install</b></a>&nbsp;&nbsp;·&nbsp;&nbsp;
  <a href="docs/PANEL-TOUR.md"><b>Take the tour</b></a>&nbsp;&nbsp;·&nbsp;&nbsp;
  <a href="docs/FAQ.md"><b>FAQ</b></a>&nbsp;&nbsp;·&nbsp;&nbsp;
  <a href="docs/API.md"><b>API</b></a>&nbsp;&nbsp;·&nbsp;&nbsp;
  <a href="docs/README.md"><b>All docs</b></a>
</p>

<p align="center">
  <img src="assets/screenshots/overview.png" alt="PlayerManager-Free dashboard: server status, TPS, uptime, online players and server details" width="100%">
</p>

---
> **⚠️ Item icons require accepting the [Minecraft EULA](https://aka.ms/MinecraftEULA).**
> Since v1.3.1, item icons are extracted at runtime from the official Mojang client jar (like BlueMap) —
> nothing Mojang-related is bundled, shipped or redistributed. On a fresh install the panel's
> **first-run wizard** walks you through accepting it — with the client-jar download and extraction
> shown as live progress — before the rest of the plugin switches on. Prefer the file? Set
> `assets.accept-download: true` in `plugins/PlayerManager-Free/config.yml` and restart.
> **No acceptance = the plugin stays in restricted setup mode (wizard only) — by design.**
> If accepting the EULA is not acceptable for your server, do not install this plugin.

## Why this exists
Running a server means, eventually, needing to know what a player did, fix what they broke, or deal with them. The usual options are all bad: hand-editing `.dat` files and praying you don't corrupt an inventory; spinning up a Node panel with its own database and a support Discord full of *"port already in use"*; or paying a subscription for moderation and logs.
**PlayerManager-Free** is one jar. Drop it in `plugins/`, restart Paper, and a full panel — dashboard, moderation, inventory editor, statistics, staff accounts, live chat, console, reports — is served straight from the plugin. No Node. No CDN. No telemetry. No bundled Minecraft textures: like BlueMap, it extracts item icons at runtime from Mojang's official client jar after you opt in to the Minecraft EULA (`assets.accept-download: true`).
It never touches `.dat` files either. Every change goes through the Paper API on the main thread; changes for offline players queue up and replay the tick they join; destructive actions write a backup snapshot first.

## Quick start
1. Grab the jar from the [latest release](https://github.com/aloramiaa/PlayerManager-Free/releases) (or [build it](docs/BUILDING.md)).
2. Put it in `plugins/` and start Paper — anything from **1.20 up to 26.4.1** works with the same jar. Use **Java 17** for 1.20/1.20.4, **Java 21** for 1.20.6 and 1.21.x, **Java 25** for 26.x. The first start writes `config.yml` and prints the panel URL plus a one-time setup code.
3. Open the panel and enter the code — the **first-run wizard** takes over: accept the [Minecraft EULA](https://aka.ms/MinecraftEULA), watch the official client jar (~40 MB) download and the item icons extract with live progress, optionally tune settings, then create the owner account. The plugin finishes starting on the spot — no second restart.
4. You're in. Offline servers can pre-place `assets/clients/client-<version>.jar` instead of downloading; the wizard detects it and skips the download.
```text
[PlayerManager-Free]  Panel: http://localhost:8080
[PlayerManager-Free]  First-run setup code: XXXXX-XXXXX
```
No default credentials exist, and the code dies the moment the owner account does. Full details in [Installation](docs/INSTALLATION.md).

### Which versions work?
| Paper line | Minecraft versions | Java |
| --- | --- | --- |
| 1.20.x | 1.20 / 1.20.1, 1.20.4 | 17 |
| 1.20.6 | 1.20.6 | 21 |
| 1.21.x | 1.21.1, 1.21.4, 1.21.11 | 21 |
| 26.x | 26.3, 26.4.1 | 25 |
One universal jar, compiled against the Paper 1.20 API with Java 17 bytecode, cross-version behaviour hidden behind a compat layer. Every release is boot-tested with the built-in self-test on a real server for each row above.

## What you get
- **Dashboard** — live TPS, uptime, build, slots, peak players, online roster with ping and playtime, and a live **Recent activity** feed of the audit log.
- **Players** — searchable directory with live counts per filter (All / Online / Offline / Banned / Whitelisted / Operators) and full profiles.
- **Moderation** — kick, warn, mute, temp ban, permanent ban, IP ban. Mandatory reasons with quick-fill chips, expiry, revocation, an append-only audit log with **CSV/JSON export**, staff notes, whitelist control. Mutes block chat *and* private messages. Bans are UUID-keyed so renames can't dodge them.
- **Player actions** — message, teleport, gamemode, heal, feed, give, effects, vitals, clear inventory, wipe, reset stats, reset advancements. Offline players queue everything (except kill) and replay in order on join — with cancel buttons and visible outcomes. **One-click backup restore**: every destructive action snapshots first, and you can roll back inventory, ender chest, position, vitals, effects, advancements and K/D from the profile.
- **Inventory editor** — all four tabs, rich hover details, enchantments, armor trims, shulker previews, search & replace, and a rotatable 3D skin model. Offline players: last snapshot with queued edits overlaid.
- **Statistics** — kills, K/D, distance, blocks, items, position, world spawn, advancement history, a **30-day playtime chart**, and nine leaderboards with sensible tie-breaking.
- **Live chat & console** — chat streamed over SSE (persisted across restarts, **searchable**) plus a permission-gated console sender with a config kill switch.
- **Reports** — players file `/report <player> <reason>` in-game; staff triage an inbox with one-click resolve. Optional Discord alerts for reports and bans.
- **Logs (optional)** — drop in [CoreProtect](https://modrinth.com/plugin/coreprotect) and the panel gains a **Logs** tab: blocks broken with coordinates, containers, items, commands, chat, sessions — searchable, paged, exportable to CSV. Nothing is duplicated; it reads CoreProtect's database. See [Player Logs](docs/LOGS.md).
- **Economy (optional)** — with [Vault](https://www.spigotmc.org/resources/vault.34315/) and an economy provider (EssentialsX, CMI, …), profiles gain a balance card with audited **give/take** buttons, quick-amount chips, a confirmation preview and a configurable per-transaction cap.
- **Equipment sync** — profiles show exactly what a player wears and holds (armor, main hand, off hand, durability), live or from the last snapshot; the 3D model renders it too — stylized armor shells per material, the player's real held-item icon in hand, and skinview3d's animated elytra wings when an elytra is equipped.
- **Ranks & groups (optional)** — [LuckPerms](https://modrinth.com/plugin/luckperms) groups (primary flagged, inherited included) on every profile. Read-only, always.
- **Real skins (optional)** — with [SkinsRestorer](https://modrinth.com/plugin/skinsrestorer), heads and the 3D model render the skin players *actually* wear on the server — the right answer on offline-mode servers. Plus a **skin history** timeline: every skin a player has worn, and since when.
- **Settings page** — every config option editable from the panel (owner-only, validated before writing, comments preserved in `config.yml`), plus About, the changelog and a live tail of the plugin's own logs.
- **Integrations status** — the Security page shows every optional hook (CoreProtect, Vault, LuckPerms, SkinsRestorer) at a glance, with versions and a plain reason when something is missing.
- **Staff** — multiple panel logins with custom roles and granular permissions (grouped picker or advanced paste). The owner account is untouchable by staff management, by design.
- **API tokens** — scoped bearer tokens for scripts and integrations; raw token shown once, revocable anytime, last-use tracked.
- **Security page** — every live session at a glance (revoke the ones that aren't you) plus the failed sign-in tail. Owner-only.
- **Command palette** — `Ctrl/Cmd+K` to jump anywhere or find a player instantly.
- **Mobile** — bottom tab bar, card layouts, bottom-sheet dialogs. Built phone-first, not squeezed.
- **Self-update** — checks GitHub Releases on startup, verifies the download against your server's version, and installs the new jar for you (one restart to finish). `/playermanager update` checks on demand.
- **A console worth looking at** — ember-gradient wordmark, live panel URL and setup code, colored only in real terminals.

A few screens:

<p align="center">
  <img src="assets/screenshots/players.png" alt="Player directory with filter tabs and search" width="48%">
  &nbsp;
  <img src="assets/screenshots/inventory.png" alt="Inventory editor with slot grid and 3D model" width="48%">
</p>
<p align="center">
  <img src="assets/screenshots/live.png" alt="Live chat and console" width="48%">
  &nbsp;
  <img src="assets/screenshots/moderation.png" alt="Moderation: whitelist, punishments, audit log" width="48%">
</p>

The [panel tour](docs/PANEL-TOUR.md) walks through every screen with what to notice.

## Under the hood
One plugin, one SQLite database (WAL, versioned migrations, serialized writer), one JDK `HttpServer` off the main thread (virtual threads on Java 21+, daemon threads on Java 17), and a plain-ES-module frontend packaged inside the jar — no build step, no CDN, no Node. The same universal jar runs on every Paper from 1.20 to 26.4.1: it is compiled against the Paper 1.20 API with Java 17 bytecode, and every version-specific API difference (potion metadata, the max-health attribute, registry constants, profile bans, virtual threads, legacy vs. modern icon model layouts) lives behind a small compat layer that is exercised by a built-in self-test on a real server for each supported version before a release ships. Main-thread dispatch with hard 10-second timeouts so a stuck request never wedges the server. The Inter font and the 3D viewer (skinview3d/Three.js, MIT) are bundled; Minecraft item icons are not — the plugin extracts them at runtime from the official client jar for your server version after explicit EULA acceptance (the first-run wizard, or `assets.accept-download`), with no Mojang textures shipped in the repository or jar. Optional integrations (CoreProtect, Vault, LuckPerms, SkinsRestorer) are compile-only hooks that degrade to "unavailable" — never a crash — when the host plugin is missing.
The self-updater verifies every download *and* checks the release's embedded compatibility metadata against your running server version — an update that doesn't support your server is refused and the current jar stays.
Details: [Building from source](docs/BUILDING.md) covers layout, tests and the local test server.

## Security, in one breath
One-time setup code; PBKDF2 (600k iterations); hashed session tokens in `HttpOnly`/`SameSite=Strict` cookies; constant-time CSRF on every cookie-authenticated mutation; strict CSP and hardened response headers; rate-limited logins and wizard unlocks; per-endpoint server-side permissions (hiding a button is never the boundary); a protected owner account; scoped bearer tokens with last-use tracking; an owner-only security page to audit and revoke sessions; validated, bounded input everywhere; parameterized SQL; Mojang skin fetches locked to `*.minecraft.net` (SkinsRestorer-sourced textures come only from the admin-installed plugin and stay size/PNG-validated); icon downloads verified by size and SHA-1 with contained runtime paths; the first-run wizard is code-gated, rate-limited and closes the rest of the API until setup completes. The full model and how to report vulnerabilities: [SECURITY.md](SECURITY.md).

## Docs
| | |
| --- | --- |
| [Installation](docs/INSTALLATION.md) | First run, setup code, updates, uninstall, reverse proxy & HTTPS |
| [Configuration](docs/CONFIGURATION.md) | Every config key, Discord webhooks, chat retention, console switch |
| [Panel tour](docs/PANEL-TOUR.md) | Screen-by-screen walkthrough |
| [Moderation](docs/MODERATION.md) | Punishments, enforcement, audit, whitelist |
| [Player actions](docs/PLAYER-ACTIONS.md) | Actions, offline queue, backups, wipes, limits |
| [Inventory](docs/INVENTORY.md) | Editor, enchantments, trims, shulkers, 3D model |
| [Statistics](docs/STATISTICS.md) | Counters, advancements, leaderboards, resets |
| [Staff & roles](docs/STAFF-AND-ROLES.md) | Accounts, roles, permissions, owner protections |
| [Live chat & console](docs/LIVE-CHAT-AND-CONSOLE.md) | Chat capture, SSE, console sender |
| [Reports & Discord](docs/REPORTS-AND-DISCORD.md) | `/report`, inbox, webhook alerts |
| [Player Logs](docs/LOGS.md) | Optional CoreProtect tab: blocks, coords, commands, chat, CSV export |
| [Updates & console](docs/UPDATES.md) | Self-update flow, `/playermanager update`, startup banner |
| [HTTP API](docs/API.md) | Full endpoint reference |
| [API tokens](docs/API-TOKENS.md) | Bearer tokens for scripts: scopes, rotation, hygiene |
| [Building from source](docs/BUILDING.md) | Gradle, tests, test server |
| [FAQ](docs/FAQ.md) | The questions people actually ask |

## Roadmap

| Release | What landed |
| --- | --- |
| `v0.1.0` – `v0.5.0` | Foundation → moderation → actions → inventory → stats |
| `v1.0.0` | Live chat & console, staff accounts & roles, Discord alerts, `/report`, reports inbox, mobile polish |
| `v1.1.0` | **Ember design overhaul** — new design system, grouped navigation, live TPS topbar, mobile bottom tab bar, bottom-sheet dialogs |
| `v1.1.1` | **Security & bug-fix audit** — permission-gated sensitive reads, owner-account protection, reserved `owner` role, role-rename integrity, mute bypass closed, `console.enabled` kill switch, bounded chat + history retention, Discord payload escaping, hardened headers, docs suite |
| `v1.2.0` | **Self-update & terminal overhaul** — startup update checker with verified downloads and safe jar swapping, `/playermanager update`, ember console banner with staged reveal |
| `v1.2.1` | **Renderer polish** — HiDPI-sharp 3D model, soft ground shadow, offscreen render pausing |
| `v1.3.0` | **Control & insight** — backup restore from the profile, scoped API tokens, owner security page (sessions + failed sign-ins), live activity feed, 30-day playtime chart, quick-fill reason chips, audit CSV/JSON export, chat history search, command palette, grouped permission picker, PWA install |
| `v1.3.1` | **Runtime icons & EULA gate** — all Mojang texture assets removed from repo/jar; item icons extracted at runtime from the official client jar (verified download, atomic publish, offline jar escape hatch); hard `assets.accept-download` gate disables the plugin and web panel until accepted; server-driven item catalog (`GET /api/items`), pixelated 16×16 icons with placeholder fallback |
| `v2.2.0` | **Integrations & first-run wizard** — Vault economy (balance card + audited give/take with caps and preview), LuckPerms groups card, SkinsRestorer real-skin rendering + skin history timeline, enable/disable toggles for every integration, Integrations status card; interactive settings editor (every config key, comment-preserving writes) with About, changelog and plugin-log tail; the hard EULA block is replaced by a code-gated, rate-limited first-run wizard (EULA → live asset download → settings → owner) that hot-completes without a restart |
| `v2.1.1` | **Pipeline repair & bind validation** — jar slimmed 13.9 → 6.5 MiB (SQLite natives trimmed to the supported platforms; build-time `verifyJarSize` guard), CurseForge upload metadata fixed with visible rejection reasons, the built jar is now attached to every GitHub release, `workflow_dispatch` re-publish for existing tags; `web.bind` rejects `address:port` at startup with a fixable error |
| `v2.1.0` | **Player Logs** — optional CoreProtect integration: Blocks/Containers/Items/Inventory/Commands/Chat/Sessions tab with coords, CSV export, permission-gated sensitive logs, profile deep-links |
| `v2.0.0` | **Universal cross-version jar** — one jar for Paper 1.20 → 26.4.1 (legacy-API baseline, compat layer for potions/attributes/registries/profile bans/threads); legacy + modern item icon extraction with tint approximations and special-model handling; Bukkit-command registration (no Brigadier); Java 17 bytecode; `compatibility.yml` embedded and enforced by the updater (refuses releases that don't support your server); boot-tested with the built-in self-test on every supported version |
Ideas for what's next? [Open an issue](https://github.com/aloramiaa/PlayerManager-Free/issues).

## Credits
**Built by [aloramia](https://github.com/aloramiaa).**
Inspired by [Minecraft Player Manager on BuiltByBit](https://builtbybit.com/resources/minecraft-player-manager.128357/) — this project is an independent, free and open-source take on the same idea.
AI was used in making this project and to save time: Qwen 4 35B A3B and Deepseek v4.1 flash 1214 proving even open source models can build things.
Thanks to [Paper](https://papermc.io/), [SQLite JDBC](https://github.com/xerial/sqlite-jdbc), [Gson](https://github.com/google/gson), [skinview3d](https://github.com/bs-community/skinview3d), [Three.js](https://threejs.org/), [Inter](https://rsms.me/inter/), Gradle, Shadow and JUnit 5.
Licensed under the [MIT License](LICENSE).
<p align="center"><sub>PlayerManager-Free is not affiliated with or endorsed by Mojang, Microsoft, or PaperMC.</sub></p>

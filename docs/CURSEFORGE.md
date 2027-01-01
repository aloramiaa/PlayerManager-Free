<p align="center"><img src="https://raw.githubusercontent.com/aloramiaa/PlayerManager-Free/main/assets/banner.webp" alt="PlayerManager-Free — Manage your server. Not your .dat files." width="100%"></p>

**Everything your Paper server's players need — moderation, inventories, stats, chat and console — in a single universal jar. No Node. No .dat edits. No telemetry.**

PlayerManager-Free serves a complete web panel straight from the plugin: no external services, no hand-edited config databases, no subscription, and nothing leaves your server. It never touches `.dat` files either — every change goes through the Paper API on the main thread, player actions for offline users queue up and replay the tick they join, and destructive actions write a backup snapshot first.

## ✨ Features

- **Dashboard** — server status, TPS, uptime, online players and server details at a glance
- **Moderation** — warnings, kicks, bans with reasons, escalation and staff notes
- **Inventory editor** — view and edit player inventories safely, with enchantments, trims, shulker previews and a 3D skin model
- **Statistics** — per-player stats, playtime and activity analysis, leaderboards
- **Economy (optional)** — with Vault + an economy provider: balance cards and audited give/take buttons with caps and confirmation previews
- **Ranks & groups (optional)** — LuckPerms groups on every profile, read-only
- **Real skins (optional)** — SkinsRestorer: heads and the 3D model show the skin players actually wear, plus a skin-change history timeline
- **Player Logs (optional)** — CoreProtect integration: blocks, containers, items, commands, chat and sessions, searchable and exportable
- **Staff accounts & roles** — owner/admin/moderator hierarchy with granular permissions
- **Live chat & console** — read and send chat, run console commands, all from the browser
- **Reports** — player reports with evidence, triage and action tracking
- **Settings page** — every config option editable from the panel, validated and comment-preserving, plus About, changelog and plugin logs
- **First-run wizard** — guided setup: EULA acceptance, icon download with live progress, settings and owner account — no restart, no hand-edited files
- **Backups** — automatic snapshots before destructive operations, one-click restore
- **Discord alerts** — get staff actions and reports pushed to your Discord
- **Self-update** — verified downloads checked against your server version
- **No telemetry** — nothing leaves your server

## 🧩 Compatibility

| | |
|---|---|
| **Server** | Paper **1.20 up to 26.4.1** — same jar, every supported version |
| **Java** | 17 for 1.20/1.20.4 · 21 for 1.20.6/1.21.x · 25 for 26.x |
| **Dependencies** | None. SQLite is embedded. |
| **Platforms** | Paper is the supported target; Spigot/Purpur should work but are unsupported |

## 🚀 Quick start

1. Drop the jar into `plugins/` and start your Paper server.
2. The first start writes `config.yml`, prints the panel URL and a one-time setup code, and enters **first-run setup mode** (restricted panel — wizard, sign-in and settings only).
3. Open the panel, enter the code, and follow the **first-run wizard**: accept the Minecraft EULA, watch the official Mojang client jar (~40 MB) download and the item icons extract with live progress (like BlueMap — nothing Mojang-related is bundled, shipped or redistributed), optionally tune settings, and create your owner account. The plugin finishes starting on the spot — **no restart needed**.
4. You're in. Offline servers can pre-place `assets/clients/client-<version>.jar`; the wizard detects it and skips the download.

> ⚠️ **EULA gate**: item icons require accepting the [Minecraft EULA](https://aka.ms/MinecraftEULA) — through the wizard or `assets.accept-download: true` in `config.yml`. Until then the plugin stays in restricted setup mode. If accepting the EULA is not acceptable for your server, do not install this plugin.

## 📸 Preview

<p align="center"><img src="https://raw.githubusercontent.com/aloramiaa/PlayerManager-Free/main/assets/screenshots/overview.png" alt="Dashboard overview" width="80%"></p>
<p align="center"><img src="https://raw.githubusercontent.com/aloramiaa/PlayerManager-Free/main/assets/screenshots/moderation.png" alt="Moderation panel" width="80%"></p>
<p align="center"><img src="https://raw.githubusercontent.com/aloramiaa/PlayerManager-Free/main/assets/screenshots/inventory.png" alt="Inventory editor" width="80%"></p>
<p align="center"><img src="https://raw.githubusercontent.com/aloramiaa/PlayerManager-Free/main/assets/screenshots/live.png" alt="Live chat & console" width="80%"></p>

## 📚 Links

- **Documentation**: [INSTALLATION.md](https://github.com/aloramiaa/PlayerManager-Free/blob/main/docs/INSTALLATION.md) · [FAQ](https://github.com/aloramiaa/PlayerManager-Free/blob/main/docs/FAQ.md) · [API](https://github.com/aloramiaa/PlayerManager-Free/blob/main/docs/API.md) · [all docs](https://github.com/aloramiaa/PlayerManager-Free/blob/main/docs/README.md)
- **Source**: [github.com/aloramiaa/PlayerManager-Free](https://github.com/aloramiaa/PlayerManager-Free)
- **Issues & support**: [GitHub Issues](https://github.com/aloramiaa/PlayerManager-Free/issues)
- **Releases**: [GitHub Releases](https://github.com/aloramiaa/PlayerManager-Free/releases)

## 📦 Why self-hosted?

Because your player data is yours. No cloud panel to pay for, no third party holding your moderation history, no hand-editing of `playerdata/*.dat` and praying you don't corrupt an inventory. If you can run Paper, you can run PlayerManager-Free.

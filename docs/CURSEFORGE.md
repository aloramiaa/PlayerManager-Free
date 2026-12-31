<p align="center"><img src="https://raw.githubusercontent.com/aloramiaa/PlayerManager-Free/main/assets/banner.webp" alt="PlayerManager-Free — Manage your server. Not your .dat files." width="100%"></p>

**Everything your Paper server's players need — moderation, inventories, stats, chat and console — in a single universal jar. No Node. No .dat edits. No telemetry.**

PlayerManager-Free serves a complete web panel straight from the plugin: no external services, no hand-edited config databases, no subscription, and nothing leaves your server. It never touches `.dat` files either — every change goes through the Paper API on the main thread, player actions for offline users queue up and replay the tick they join, and destructive actions write a backup snapshot first.

## ✨ Features

- **Dashboard** — server status, TPS, uptime, online players and server details at a glance
- **Moderation** — warnings, kicks, bans with reasons, escalation and staff notes
- **Inventory editor** — view and edit player inventories safely through the API
- **Statistics** — per-player stats, playtime and activity analysis
- **Staff accounts & roles** — owner/admin/moderator hierarchy with granular permissions
- **Live chat & console** — read and send chat, run console commands, all from the browser
- **Reports** — player reports with evidence, triage and action tracking
- **Backups** — automatic snapshots before destructive operations
- **Discord alerts** — get staff actions and reports pushed to your Discord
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
2. The first start writes `config.yml` and **disables the plugin until you accept the Minecraft EULA** — set `assets.accept-download: true` (the console prints the exact block to add).
3. Restart. On first gated start the plugin downloads the official Mojang client jar (~40 MB) in the background to extract item icons, like BlueMap does — nothing Mojang-related is bundled, shipped or redistributed.
4. Open the URL the console prints, enter the one-time setup code, and create your owner account.

> ⚠️ **EULA gate**: without `assets.accept-download: true` the plugin will not enable — no panel, no commands, no services. If accepting the Minecraft EULA is not acceptable for your server, do not install this plugin.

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

# FAQ

Short answers. Deeper ones live in the [other docs](README.md).

## General

**Is it free?**
Yes — MIT licensed, no paid tier, no telemetry, no license server. If it ever
stops working on a new Paper version, fix it yourself or wait for an update;
that's the deal with free software.

**Does it work on offline-mode (cracked) servers?**
Yes. The panel has its own accounts, completely separate from Minecraft
accounts. On offline-mode servers skins come from generated placeholders
(deterministic per UUID) instead of Mojang.

**Why can't I log in with my Minecraft account?**
By design. Panel access is a staff concern, not a player concern. You get one
owner account (created with the one-time setup code) plus as many staff
accounts and roles as you want.

**Why is the panel stuck in "first-run setup mode"?**
Since v1.3.1 item icons are extracted at runtime from Mojang's client jar instead of being bundled, behind an explicit EULA gate. While `assets.accept-download` is `false` the plugin runs in **first-run setup mode**: the panel is reachable but restricted (wizard, sign-in and settings only) until the EULA is accepted. On a fresh install the **first-run wizard** walks you through it — open the panel, enter the setup code from the console, accept the EULA, watch the client jar (~40 MB) download with live progress, then create the owner account; the plugin finishes starting without a restart. Prefer a file? Add this to `config.yml` and restart:

```yaml
assets:
  accept-download: true
```

Existing configs created by v1.3.0 or earlier have no `assets:` section, so they default to `false` after an upgrade. Turning the flag back off puts the plugin in setup mode again — a signed-in owner can finish the wizard from the panel without a setup code. If the download fails, the panel keeps running with placeholder icons and the console logs the hosts to allowlist; offline servers can pre-place `assets/clients/client-<version>.jar`.

**Why is the Economy card (or groups card, or Logs tab) missing?**
Each optional integration shows up only when its host plugin is present and healthy: Economy needs Vault **plus** an economy provider (EssentialsX, CMI, …), groups need LuckPerms, real skins need SkinsRestorer, Logs need CoreProtect v24+. Check the **Integrations** card on the Security page (owner-only) — it lists every hook with its version and a plain reason when something is missing. Every integration also has an `enabled: auto|true|false` toggle in `config.yml` (or the Settings page).

**Why does the panel show the wrong skin for a player?**
On offline-mode servers the skin a player actually wears usually comes from SkinsRestorer, not Mojang. Install SkinsRestorer and the panel renders the real server skin (heads and the 3D model) automatically; without it, offline-mode servers get deterministic placeholder skins. Check the **Integrations** card to see whether SkinsRestorer was detected.

**Can I edit the config from the panel?**
Yes — the owner-only **Settings** page edits every configurable option, validates before writing, and preserves the comments in `config.yml`. Changes apply on the next restart (the page says which ones matter). The EULA toggle keeps its own explicit acceptance ceremony.

**Will it slow my server down?**
No. SQLite runs in WAL mode with a single serialized writer, status snapshots
are captured once per second on the main thread, playtime checkpoints and
inventory/stats snapshots happen every 60 seconds (configurable), and all web
work runs off the main thread (virtual threads on Java 21+, daemon threads on Java 17). Player actions dispatch to
the main thread with a 10-second timeout so a stuck request can't wedge the
server.

**Does it touch `.dat` files?**
Never. Every read and write goes through the Paper API. Offline inventories
and stats come from snapshots the plugin captured through the API while the
player was last online.

## Setup & access

**I missed the setup code.**
Run `/playermanager code` **from the server console** while setup is still
open. In-game it refuses — the code is console-only by design.

**The panel port is taken / it won't start.**
Change `web.port` in `config.yml` and restart, or set it to `0` for a random
free port. The actual URL is always printed in the console at startup.

**I lost the owner password. What now?**
There is deliberately no recovery path — the panel never stores plaintext
passwords and staff management can't reset the owner. If you're truly locked
out: stop the server, delete `plugins/PlayerManager-Free/data.db`, restart and
run first-run setup again. Your world and player data are untouched; you lose
panel accounts, punishments history, notes, reports and chat history. (A
console-based owner reset is a reasonable feature request — open an issue.)

**Can I access the panel from my phone / outside my home?**
Phone: yes, the layout is built for it (bottom tab bar, card lists, sheet
dialogs). Outside: put it behind a reverse proxy with HTTPS as described in
[Installation](INSTALLATION.md), or tunnel it (Tailscale/SSH). Don't expose
plain HTTP to the internet.

## Moderation & actions

**Do bans survive player renames?**
Yes. Panel bans are written to Paper's *profile* ban list keyed by UUID, and
the join check matches the UUID, not the name.

**What does an IP ban actually ban?**
The address the plugin recorded for that player on a previous join — not a
guess, and not the whole subnet. If the player never joined through this
server, there's no recorded address to ban.

**Does mute stop private messages?**
Yes. Muted players are blocked from chat *and* from `/msg`, `/tell`, `/w`,
`/t` and `/r`.

**A player is offline — can I still act on them?**
Mostly, yes. Message, teleport, gamemode, give, effects, vitals, clear
inventory, wipe, reset stats and reset advancements all queue and replay the
tick they join, in the order you issued them. Only **kill** requires online.
The profile shows the queue, and you can cancel queued actions.

**Can I undo a wipe?**
Yes, from the panel. Every destructive action (wipe, stats reset, advancement
reset) writes a full snapshot before changing anything, and the profile's
**Backups** panel lets anyone with `playermanager.actions.restore` restore
any of them — the restore takes its own backup first, so even the undo is
undoable. Only aggregate per-material counters (blocks mined, distance, items,
mob kills) can't be written back through the server API and are left as they
are. See [Player actions](PLAYER-ACTIONS.md#restoring-a-backup).

**Where do I see what staff did?**
Moderation → Audit log. Every moderation action, player action, note change
and whitelist toggle is recorded with actor, target, time and detail. The log
is append-only, filterable, and exportable as CSV or JSON. The overview also
shows the last few entries as a live **Recent activity** feed.

## Data & privacy

**Does the panel log what players break and say?**
Not on its own — but if you install [CoreProtect](https://modrinth.com/plugin/coreprotect) (v24+), the optional **Logs** tab reads its database: blocks (with coordinates), containers, items, inventory, commands, chat and sessions. See [Player Logs](LOGS.md). Without CoreProtect the tab is simply absent.

**Do I need CoreProtect?**
No. The panel never requires it; the Logs tab is an integration, not a dependency. Block logging with coordinates, command history and rollbacks are CoreProtect's job — this plugin just shows that data nicely.

**Who can see chat?**
Anyone with the moderation view permission. Chat is captured for staff
monitoring; if that doesn't fit your server, don't install the panel or don't
grant the permission — there's no per-message filter.

**How long is chat kept?**
The newest `chat.log-limit` messages (default 200, max 1000). Older rows are
trimmed at startup. Messages longer than 320 characters are truncated on
capture.

**What exactly is in `backups/`?**
One gzipped JSON file per destructive action: UUID, name, timestamp, position,
game mode, vitals, inventory/ender chest contents (serialized `ItemStack`s),
active effects, statistics and completed advancements. Nothing else.

**Does the panel phone home?**
No telemetry, analytics or license checks. Outbound requests are only what
you enable: the GitHub release check (self-update, on by default), the
Minecraft client jar download from `piston-meta.mojang.com` /
`piston-data.mojang.com` for icon extraction (only when
`assets.accept-download: true`), Discord webhook alerts if configured, and
skin fetches to `*.minecraft.net` on online-mode servers.

## Compatibility

**Does it work with ViaVersion/ViaBackwards?**
It runs alongside them fine. The panel talks to the Paper API, not the
protocol, so protocol translation plugins don't affect it.

**Does it conflict with other moderation plugins?**
It can coexist, but two plugins enforcing bans/mutes independently is how
servers get confusing states. Pick one source of truth. The panel does write
to Paper's native ban lists, so vanilla `/ban` and the panel see the same
bans.

**What Java and Paper versions?**
Java 17+, Paper 1.20 through 26.4.1 — one universal jar for every supported
release. Java 17 runs 1.20–1.20.4, Java 21 runs 1.20.6 and 1.21.x, Java 25
runs 26.x. Every release is boot-tested with the built-in self-test on real
servers across that whole matrix (1.20.1, 1.20.4, 1.20.6, 1.21.1, 1.21.4,
1.21.11, 26.3, 26.4.1).

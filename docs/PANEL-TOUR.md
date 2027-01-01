# Panel tour

A walk through every screen, what it does, and the details worth noticing.
Screenshots are from a live test server.

## First-run wizard

![Wizard](../assets/screenshots/wizard-eula.png)

A fresh install meets a guided wizard instead of a wall of config: enter the
one-time code printed in the console (the unlock screen —
`assets/screenshots/wizard-unlock.png`), accept the Minecraft EULA, watch the
client jar download and the item icons extract with **live progress**,
optionally tune settings, and create the owner account. The plugin finishes
starting on the spot — no restart, no hand-edited files. Until setup
completes, the rest of the API stays closed (`409 setup_required`), so a
half-configured panel can't leak or misbehave.

## Shell

![Shell](../assets/screenshots/overview.png)

The sidebar groups navigation into **Panel** (Overview, Players),
**Moderation** (Moderation, Reports), **Operations** (Stats, Live, Logs) and
**Team** (Staff, plus **Security** and **Settings** for the owner). The topbar carries the breadcrumb,
a live server chip (TPS + online count, colored by TPS health), the SSE
connection state and the panel version. Press **Ctrl/Cmd+K** anywhere for the
command palette — jump to any page or search players by name.

On phones the sidebar becomes a slide-in drawer and a **bottom tab bar** takes
over the four main sections; **More** opens the drawer for the rest.

## Overview

The dashboard: a server hero card (software, build, mode, TPS, chips), four
stat tiles (players online, peak, slots, uptime — uptime ticks live), the
online roster with ping and playtime, a server details panel with the MOTD,
and a **Recent activity** feed — the last few audit entries, live over SSE as
they happen, with a link to the full audit log. Everything refreshes over
SSE; if the stream drops, the panel falls back to polling and the topbar pill
tells you which mode you're in.

## Players

![Players](../assets/screenshots/players.png)

The directory. Filter tabs (All / Online / Offline / Banned / Whitelisted /
Operators) each show a live count, search matches name or UUID, and the table
shows head, status pills, ping, playtime and last seen. Rows sort online-first,
then name. Click any row for the full profile. On phones the table becomes
cards.

## Player profile

![Profile](../assets/screenshots/profile.png)

The hub. Banner, head, name, flags (Online/Offline, OP, Whitelisted, Banned),
UUID with copy button, and four stat cards (ping, playtime, first seen, last
seen). Below: the action panel (all player actions with permission-gated
tiles, quick-fill reason chips in every moderation dialog), punishments, staff
notes, the inventory editor, the statistics panel and a **Backups** panel —
every snapshot taken for this player, one click to restore (see
[Player actions](PLAYER-ACTIONS.md#restoring-a-backup)). Offline profiles show
a **Snapshot** badge on cached data and a queued actions block with cancel
buttons.

Since v2.2 the profile also carries integration cards, each shown only when
its hook is live: **Economy** (balance with give/take, quick-amount chips and
a confirmation preview — audited), **Ranks & groups** (LuckPerms groups,
primary flagged, read-only) and **Skin history** (the timeline of skins this
player has worn, with the source — server or Mojang — for each).

Since v2.3 there is also an **Equipment** card: helmet, chestplate, leggings,
boots, main hand and off hand with real item icons, names and durability
bars — live for online players, last snapshot for offline ones. The 3D model
wears the same equipment: armor shells per material, the real held-item icon
in hand, and animated elytra wings.

## Inventory editor

![Inventory](../assets/screenshots/inventory.png)

Four tabs — inventory (36 slots, split into storage and hotbar), armor,
off-hand, ender chest (27). Hover any slot for a rich tooltip: material,
custom name, amount, durability, enchantments, stored enchantments, armor
trim, potion, shulker contents. Enchanted items carry the classic purple
glint; trimmed armor carries a trim dot. Item icons are extracted at runtime
from the official client jar; if extraction is still running or unavailable,
missing icons use the plugin's placeholder sprite. The side panel shows the player's 3D
model — drag to rotate, scroll to zoom, idle animation with pause/reset
controls, slim/classic detected from the skin — rendered at your display's
pixel ratio, standing on a soft ground shadow, and pausing rendering entirely
while scrolled out of view. Editing: click a slot to set/clear it, edit enchantments and trims, or
use search & replace across tabs. Offline? You're viewing the last snapshot
with queued edits overlaid in order.

## Statistics

![Stats panel](../assets/screenshots/stats-panel.png)

Per-player counters (kills, deaths, K/D, mobs, distance, blocks mined, items
used/picked up), current position and world spawn, a **30-day playtime chart**
(sessions attributed to the day they started), and the completed advancement
history with icons, frames (task/goal/challenge) and first-seen times. Online
players read live values; offline players show the cached snapshot with a
**Snapshot · time ago** pill.

## Leaderboards

![Leaderboards](../assets/screenshots/stats.png)

Nine metrics — kills, K/D, mob kills, deaths, blocks mined, distance, items
used, items picked up, advancements. Zero-value players are filtered out, ties
break sensibly (kills, then fewer deaths for K/D, then name), online players
get live values overlaid on cached rows, and every row links to the profile.

## Moderation

![Moderation](../assets/screenshots/moderation.png)

The whitelist switch up top (server-wide, permission-gated, publishes to every
open panel instantly). Active punishments with type, state, reason, expiry and
one-click revoke. The audit log lists every moderation and player action with
actor, target, time and detail — filterable by target and action, and
exportable as **CSV or JSON** from the panel header.

## Reports

![Reports](../assets/screenshots/reports.png)

The inbox for in-game `/report` filings: reporter → target, reason, time,
Open/Resolved/All filter, pagination, one-click resolve. New reports stream
in over SSE while you watch.

## Live chat & console

![Live](../assets/screenshots/live.png)

Chat as it happens, persisted so history survives restarts, with relative
timestamps. The search box filters the persisted history by message or player
name (debounced, wildcard-safe) while the live stream keeps filling underneath.
The console sender (permission + `console.enabled` required) dispatches on the
Paper main thread with a 10-second timeout and echoes each command and result
in the panel.

## Logs

![Logs](../assets/screenshots/logs.png)

Available when [CoreProtect](https://modrinth.com/plugin/coreprotect) (v24+) is
installed; otherwise the tab explains itself in an empty state. Type tabs on the
left of the toolbar (Blocks, Containers, Items, Inventory, Commands, Chat,
Sessions — the last three only for roles with the sensitive permission), a
player-name filter and a time window on the right, CSV export, and the table
itself: when · player · action · position (`world x, y, z`) · detail
(amount × item, or the command/chat text) · rollback marker. A **Logs** button
on every player profile deep-links here with the filter pre-filled.

## Staff

![Staff](../assets/screenshots/staff.png)

Roles on the left (name + granular permission list, grouped picker or
advanced paste), staff accounts on the right (display name, username, role,
last login, disabled state). Create, edit, disable, reset passwords, delete.
The owner account is shown but protected — staff management can't touch it.
Below them sits **API Tokens**: create scoped bearer tokens for scripts
(raw token shown once), see last use, revoke. See
[Staff & roles](STAFF-AND-ROLES.md) and [API tokens](API-TOKENS.md).

## Security

![Security](../assets/screenshots/security.png)

Owner-only. Every live panel session with its IP, last-seen time and expiry —
your own marked "This session" — and a revoke button for the rest. Below, the
tail of failed sign-in attempts, and since v2.2 an **Integrations** card:
every optional hook (CoreProtect, Vault, LuckPerms, SkinsRestorer) with its
version and an "active"/"inactive" pill — with the plain reason when something
is missing, so "where is my economy card?" is a glance, not a debugging
session. Also useful after a shared-password situation: revoke everything that
is not you.

## Settings

![Settings](../assets/screenshots/settings.png)

Owner-only, since v2.2. The whole plugin configuration in one place: grouped
rows for Panel & web, Plugin integrations, Skins & icons, Features & alerts,
Data & limits and CoreProtect logs. Values are validated before anything is
written, saved back to `config.yml` in place (comments preserved) and applied
on restart. Below the editor: **About** (versions, server info), the
**changelog**, and a live tail of the plugin's own log output. A fresh install
meets a subset of this during the first-run wizard.

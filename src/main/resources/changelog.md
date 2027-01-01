# Changelog

## v2.3.0

### Equipment sync & 3D equipment
- New **Equipment card** on player profiles: helmet, chestplate, leggings,
  boots, main hand and off hand — real item icons, names, stack counts and
  durability bars. Live for online players, last snapshot for offline ones.
- Inventory snapshots now capture the **held hotbar slot**, so the main hand
  stays accurate after the player leaves (older snapshots simply show no main
  hand rather than guessing).
- The **3D model renders equipment**: stylized armor shells tinted per
  material (leather/chainmail/iron/gold/diamond/netherite/turtle, plus
  pumpkin helmets), the player's **actual held-item icon** in the hand as a
  camera-facing slab, and skinview3d's built-in **animated elytra wings**
  when an elytra is equipped. Original approximation colors — no Mojang
  textures involved.
- New endpoint: `GET /api/players/{uuid}/equipment`.

## v2.2.0

### First-run setup wizard
- The hard EULA block is replaced by a guided in-panel setup: accept the
  Minecraft EULA, watch the client-jar download and icon extraction with live
  progress, optionally tune settings, create the owner account — the plugin
  then finishes starting without a restart.
- The wizard is gated by the one-time console setup code, rate-limited, and
  the rest of the API stays closed until setup completes.
- Upgraders with a completed setup boot normally; anyone missing the EULA
  acceptance sees only that step.

### Plugin integrations (all optional, all with enable/disable toggles)
- Economy via Vault: balance display and give/take buttons on player
  profiles, validated and audit-logged with before/after balances.
- LuckPerms: read-only "Ranks & groups" card on profiles.
- SkinsRestorer: heads and the 3D model render the skin players actually
  wear on the server (offline-mode friendly), with reflective fallback to
  Mojang profiles.
- Skin history: the panel records skin changes over time and shows them on
  profiles.
- New "Integrations" status card on the Security page: every hook at a
  glance, with versions and reasons when something is missing.

### Interactive settings editor
- Every configurable option is editable from the panel (Settings page),
  written back to config.yml in place — comments preserved — with validation
  before anything is saved. Changes apply on restart.
- The EULA toggle keeps its own explicit acceptance ceremony.

### Info & diagnostics
- About card (versions, server info), changelog, and a live tail of the
  plugin's own logs on the Settings page.

### Packaging & pipeline
- Jar slimmed 13.9 → 6.5 MiB (SQLite natives trimmed to supported platforms)
  with a build-time size guard.
- Publish workflow repaired: Hangar/CurseForge/Modrinth all receive releases,
  the jar is attached to every GitHub release, and failed uploads now print
  the API's error body.

## v2.1.1
- Pipeline repair (jar slimming, CurseForge metadata, jar attached to
  releases, workflow_dispatch re-publish).
- web.bind rejects "address:port" at startup with a fixable error.

## v2.1.0
- Player Logs: optional CoreProtect integration — blocks, containers, items,
  inventory, commands, chat and sessions, searchable, CSV export.

## v2.0.0
- Universal cross-version jar: one jar for Paper 1.20 through 26.4.1.
- Legacy + modern item icon extraction, server-version-aware updater,
  Java 17 bytecode, boot-tested self-test on every supported version.

## v1.x
- v1.3.1 runtime icons & EULA gate · v1.3.0 control & insight · v1.2.x
  self-update & renderer polish · v1.1.x security audit & design overhaul ·
  v1.0.0 live chat, console, staff accounts, Discord alerts, reports.

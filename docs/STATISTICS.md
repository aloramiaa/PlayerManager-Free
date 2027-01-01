# Statistics & leaderboards

Per-player statistics and server-wide leaderboards, read live from the Paper
API for online players and from cached snapshots for offline ones.

## What's tracked

**Counters** — player kills, deaths, K/D ratio, mobs killed, distance
travelled (stored in centimeters, shown in meters), blocks mined, items used,
items picked up.

**Position** — current world, coordinates, facing (yaw/pitch) and the spawn
location of the player's current world.

**Advancements** — every completed advancement with title, description, frame
type (task / goal / challenge), icon and first-seen time, plus total and
percentage completion. Advancement icons use the same runtime-extracted icon
set as the inventory, with the placeholder sprite until extraction completes.

## Live vs snapshot

- **Online** — values are read from the Paper API on the main thread at
  request time; the panel shows a `live` badge.
- **Offline** — the last captured snapshot is shown with a `Snapshot · time
  ago` pill. Snapshots are captured on join, on quit, after resets/wipe, and
  on a heartbeat (every `playtime-checkpoint-seconds`, default 60) while the
  player is online.

## Leaderboards

Nine metrics: kills, K/D, mob kills, deaths, blocks mined, distance, items
used, items picked up, advancements.

- Players with zero value for the metric are filtered out.
- Ties break by kills, then fewer deaths (for K/D), then name
  (case-insensitive), then UUID — deterministic ordering, no flicker.
- Online players get live values overlaid on cached rows.
- Every row links straight to the profile.

## Resets

**Reset statistics** and **reset advancements** live on the profile's stats
panel. Each:

- requires its own permission (`playermanager.actions.stats.reset` /
  `playermanager.actions.advancements.reset`),
- writes a backup snapshot first (see [Player actions](PLAYER-ACTIONS.md#backups)),
- works online immediately or queues for offline players,
- refreshes the cached snapshot afterwards,
- is audited (`action.stats.reset` / `action.advancements.reset`),
- leaves the other system and the inventory untouched.

While an offline reset is pending, the profile shows a queued notice.

## Permissions

`playermanager.stats.view` gates every stats endpoint — the profile stats
panel, the leaderboard page and the API.

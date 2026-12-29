# Player actions (Stage 3)

Design notes for the player action system shipped in `v0.3.0`.

## Scope

Message, teleport, gamemode, kill, heal, feed, give item, add/clear potion
effects, edit health/hunger/XP, clear inventory and wipe player data.

Every action has a server-side permission node under `playermanager.actions.*`
and writes an `action.<name>` audit entry with the sanitized payload and a
`queued` flag.

## Online vs offline

- **Online** — validated and applied on the Paper main thread immediately
  (`ActionService.callOnMainThread`, 10 second timeout, `ApiException`
  propagated back to HTTP). Returns `200 { queued: false, action, summary }`.
- **Offline** — actions are validated at request time and stored in
  `pending_actions` with `status = PENDING`. The response is
  `202 { queued: true, action, summary, pendingId }`. Each action is replayed
  in request order one tick after the player joins and moves to `APPLIED` or
  `FAILED` (with the error message) so failures are visible in the database.
- **Kill** requires the player to be online (`409 player_not_online`). Every
  other action can be queued for the next join, including wipe.
- The profile UI shows an offline notice when the target is offline, a live
  vitals strip when online, and a "Queued for next join" list with cancel
  buttons for staff who hold the matching action permission.

## Validation limits (`ActionRules`)

| Action | Validation |
| --- | --- |
| `message` | 1–500 characters after trim |
| `teleport` | `mode` is `spawn` or `coordinates`; X/Z within ±30,000,000; Y in -2048..2048; optional world must exist (checked server-side when offline) |
| `gamemode` | `SURVIVAL`, `CREATIVE`, `ADVENTURE` or `SPECTATOR` |
| `give` | real item (not air); amount 1–2304; stacks overflow into drops at the player's feet |
| `effects.add` | valid `Registry.EFFECT` entry; duration 1–604800 seconds; amplifier 0–255 (UI shows 1-based level) |
| `vitals` | at least one of health 1–20, hunger 0–20, XP level 0–100000 |
| `wipe` | `confirmName` must equal the target's name (case-insensitive, trimmed) |

All other actions take no body. `kill` ignores bodies; `heal` restores full
health and clears fire; `feed` restores hunger/saturation to 20 and clears
exhaustion.

## Wipe and backups

- Wipe is an API-level reset, never a `.dat` file deletion:
  respawns a dead player, closes open inventories, clears inventory, armor,
  off-hand, ender chest, potion effects, fire and fall distance, resets XP
  level/progress/total, hunger/saturation/exhaustion, health, every statistic
  and every advancement, then teleports to the overworld spawn.
- Account, punishments, staff notes, whitelist and operator status are left
  untouched.
- A backup is written **before** anything changes. `PlayerBackupService`
  captures a gzipped JSON snapshot to
  `plugins/PlayerManager-Free/backups/<uuid>-<id>.json.gz` with location,
  gamemode, vitals, inventory/ender chest slots (Base64 of
  `ItemStack.serializeAsBytes()`) and active effects. The `backups` table
  indexes the file (`status = ready`).
- For an offline queued wipe a placeholder backup row (`status = queued`) is
  created at request time. On join the snapshot is attached and written before
  the wipe runs; cancelling the queued action marks the placeholder
  `cancelled`. A failed write marks it `failed` and fails the queued action
  without changing the player.
- One-click restore from these snapshots arrives with Stage 6 backups/undo.

## API and errors

Routes live in `web/ActionRoutes`, all under `/api/players/{uuid}/actions`:
`GET` for context, `POST message|teleport|gamemode|kill|heal|feed|give|
effects|vitals|inventory/clear|wipe`, `DELETE effects` to clear effects, and
`DELETE /api/actions/pending/{id}` to cancel a queued action (204).

Context (`GET .../actions`) returns `{ online, pending, worlds, effects, live }`
where `live` is present only while the player is online and includes vitals,
gamemode, position/world and active effects.

Error codes: `400 bad_request` for validation, `403 permission_denied`,
`404 not_found` for unknown player/pending id, `409 player_not_online` or
`action_not_pending`, and `503 server_busy/server_unavailable` when the main
thread does not answer in time.

Permission nodes: `playermanager.actions.{message,teleport,gamemode,kill,heal,
feed,give,effects,vitals,inventory,wipe}`.

## UI

- Profile page panel (`views/actions-ui.js`) groups actions into
  Communication, Position & state, Items & effects and Danger zone. Tiles
  render only when the account has the matching permission; Kill is disabled
  while the player is offline.
- Dialog forms (`views/player-actions.js`) reuse `openDialog`: textarea
  message, teleport destination + world + coordinates, gamemode select, item
  picker backed by `/icons/index.json`, effect/level/duration, vitals form,
  confirm dialogs, and the wipe form requiring the player's typed name.
- Live updates reuse the existing `players.changed` / `pm:players` refresh so
  queued lists, online banners and vitals reflect changes from other staff or
  the player joining/leaving.

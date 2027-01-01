# Player actions

The action system behind the profile's action panel. One pipeline for
everything: **validate → permission check → main thread (10s timeout) → audit
entry → backup where it matters.**

## The actions

| Action | Permission | Limits | Offline queue |
| --- | --- | --- | --- |
| Message | `playermanager.actions.message` | 1–500 characters | ✅ |
| Teleport | `playermanager.actions.teleport` | world spawn or coordinates; X/Z within ±30,000,000, Y within −2048..2048; optional yaw/pitch; world must exist | ✅ |
| Game mode | `playermanager.actions.gamemode` | survival / creative / adventure / spectator | ✅ |
| Kill | `playermanager.actions.kill` | — | ❌ online only |
| Heal | `playermanager.actions.heal` | full health, fire cleared | ✅ |
| Feed | `playermanager.actions.feed` | full hunger + saturation | ✅ |
| Give item | `playermanager.actions.give` | valid item, amount 1–2,304; leftovers drop at the player's feet | ✅ |
| Potion effects | `playermanager.actions.effects` | valid effect; duration 1–604,800s; amplifier 0–255; ambient/particle flags; clear is a DELETE on the same path | ✅ |
| Vitals | `playermanager.actions.vitals` | health 1–20 (clamped to max), hunger 0–20, XP level 0–100,000 — at least one required | ✅ |
| Clear inventory | `playermanager.actions.inventory` | inventory + armor + off-hand (ender chest untouched — that's what wipe is for) | ✅ |
| Wipe player data | `playermanager.actions.wipe` | requires typing the player's name to confirm | ✅ |
| Reset statistics | `playermanager.actions.stats.reset` | zeroes every Paper statistic | ✅ |
| Reset advancements | `playermanager.actions.advancements.reset` | revokes every awarded criterion | ✅ |
| Restore from backup | `playermanager.actions.restore` | version-2 snapshot | ✅ (replays on join) |

Queued offline actions can be cancelled from the profile until they replay
(`DELETE /api/actions/pending/{id}`, permission of the underlying action).

## Online vs offline

- **Online** — applied on the Paper main thread immediately, response `200`
  with `{ queued: false, … }`. If the main thread doesn't answer within 10
  seconds the request fails with `503` — the panel never hangs, and the server
  never queues work behind a dead request.
- **Offline** — validated at request time (item keys, worlds, ranges), stored
  in `pending_actions`, response `202` with a `pendingId`. On the player's
  next join they replay **one tick later, in request order**, and each row
  ends `APPLIED` or `FAILED` (with the error text) — failures are visible in
  the profile, never silent.

## Wipe player data

An API-level reset, not a `.dat` deletion. It:

1. respawns the player if dead and closes open menus,
2. clears inventory, armor, off-hand, ender chest, effects, fire, fall distance,
3. resets XP, hunger, health, statistics and advancements,
4. teleports to the overworld spawn,
5. **keeps** the account, punishments, notes, whitelist and operator status.

The panel requires the player's exact name typed into the confirm dialog
(matched case-insensitively server-side too), and a backup is written first.

## Backups

Wipe, stats reset and advancement reset write a **versioned gzipped JSON
snapshot** to `plugins/PlayerManager-Free/backups/` before anything changes:
position, game mode, vitals, inventory/ender chest (serialized `ItemStack`s),
active effects, statistics and completed advancements.

- Online actions: snapshot written at request time, before the mutation.
- Offline actions: a placeholder row is created now; the snapshot is attached
  the moment the player joins, immediately before replay.
- Cancelling a queued action cancels its placeholder backup.
- If the snapshot write fails, the action fails too — nothing changes without
  a way back.

## Restoring a backup

One-click restore is built in. Anyone holding `playermanager.actions.restore`
can open the **Backups** panel on the player profile, see every snapshot
taken for that player (wipes, stats resets, advancement resets, and earlier
restores) and click **Restore**.

- A fresh pre-restore backup is written **first** — the restore itself is
  undoable.
- The snapshot (version 2) is applied on the main thread: inventory, armor,
  off-hand, ender chest, game mode, position, vitals (health, hunger,
  saturation, exhaustion, XP level), potion effects, advancements (all
  criteria are awarded, not just the root) and the kills/deaths statistics.
- Aggregate per-material counters — blocks mined, distance travelled, items
  used/picked up, mob kills — are spread across thousands of statistics that
  the server API cannot write back individually, so they are intentionally
  left untouched. This is the one part of a wipe that is not reversible.
- Online players restore immediately; offline players queue and replay on
  next join, like every other action. Restores are audited (`restore`) and
  backed up like everything else.
- Aggregate retention is configurable at `backups.retention-days`
  (default 30 — older backups and their files are pruned at startup;
  `0` keeps everything).

The restore endpoint lives at `POST /api/players/{uuid}/backups/{id}/restore`
and requires the snapshot to be a readable, version-2 file; anything else is
rejected with `backup_invalid` / `backup_unsupported` rather than applied
partially.

## Resets

- **Reset statistics** zeroes every Paper statistic through
  `Player.setStatistic` (block/item/entity statistics handled best-effort per
  type) and refreshes the cached snapshot. Advancements and inventory are
  untouched.
- **Reset advancements** revokes every awarded criterion through the Paper
  API and clears the cached advancement history. Stats and inventory are
  untouched.

Both are audited, backed up, and queueable for offline players.

## Economy (Vault)

Since v2.2 there is one more player action family, and it works differently:
with [Vault](https://www.spigotmc.org/resources/vault.34315/) and an economy
provider installed, profiles gain an **Economy** card — balance, quick-amount
chips, and give/take with a confirmation preview showing the exact resulting
balance.

- Permissions: `playermanager.economy.view` (read the balance) and
  `playermanager.actions.economy` (give/take) — a view-only moderator can
  watch balances without being able to move money.
- Vault has no set-balance operation, so the panel offers **give and take**
  only; `take` is capped at the current balance and every transaction is
  capped by `economy.max-amount`.
- Transactions run immediately (online or offline — the provider handles
  offline balances) and are audit-logged as `action.economy.give` /
  `action.economy.take` with both balances. There is no backup snapshot:
  money movement is the primitive itself.

## Auditing

Every action writes an `action.<name>` audit entry (e.g. `action.give`,
`action.effects.add`, `action.wipe`, `action.pending.cancel`) with the
sanitized payload, a `queued` flag, and `pendingId`/`backupId` where
applicable. Replay outcomes live on the pending row.

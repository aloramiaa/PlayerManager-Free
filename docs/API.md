# HTTP API

The panel's JSON API. Base URL is the panel bind address (default
`http://127.0.0.1:8080`). All responses are JSON unless noted.

## Conventions

- **Auth** — either a `pm_session` HttpOnly cookie **or** a bearer token:
  `Authorization: Bearer pmf_…`. Bearer tokens are created and revoked from
  the panel (Staff → API Tokens) or via the tokens endpoints, and carry a
  subset of the creator's permissions. Endpoints marked 🔒 need one or the
  other, otherwise `401`.
- **CSRF** — every mutating cookie-authenticated request (POST/PUT/DELETE)
  must send the session's `X-CSRF-Token` header, otherwise
  `403 csrf_invalid`. The token comes from `POST /api/login` or
  `GET /api/session`. Bearer-token requests carry no cookie, so CSRF is not
  applied to them.
- **Errors** — `{ "error": { "code": "...", "message": "..." } }` with a
  matching status: `400` bad input · `401` unauthenticated · `403`
  forbidden / CSRF / permission · `404` not found · `409` conflict · `413`
  payload too large · `415` wrong content type · `429` rate limited or too
  many live streams · `500` server error · `503` server busy/shutting down.
- **Bodies** — JSON only (`Content-Type: application/json`), max 64 KB.
- **Accepted** — actions against offline players return `202` with
  `queued: true` and a `pendingId`; the same action returns `200` with
  `queued: false` when applied immediately.
- **Time** — epoch milliseconds.
- **Permissions** — noted per endpoint; the owner role (`*`) has all. Checks
  are server-side on every request.

## Session

### `GET /api/session`

Public. Current session state:

```json
{
  "setupRequired": false,
  "version": "2.2.0",
  "authenticated": true,
  "account": {
    "id": 1,
    "username": "aloramia",
    "displayName": "aloramia",
    "role": "owner",
    "permissions": ["*"],
    "lastLoginAt": 1798472429000
  },
  "csrfToken": "…",
  "consoleEnabled": true,
  "wizard": {
    "needed": false,
    "eulaAccepted": true,
    "unlocked": false,
    "ownerExists": true,
    "assets": { "phase": "done", "done": true, "error": null,
                "downloadedBytes": null, "totalBytes": null, "extractedIcons": 1234 }
  }
}
```

`consoleEnabled` appears only for authenticated sessions. When not
authenticated, `account` and `csrfToken` are `null` and a stale cookie is
cleared. The `wizard` block drives the first-run UI: `needed: true` means
setup is incomplete and only the wizard/sign-in/settings endpoints answer
(`409 setup_required` elsewhere).

### `POST /api/setup` 🔓 (first run only)

`{ "code": "XXXXX-XXXXX", "username": "...", "password": "...", "confirmPassword": "..." }`
— creates the owner account with the one-time console code (or with a valid
wizard setup-session cookie — the wizard unlocks with the code first, so the
final step needs no code re-entry). Requires the Minecraft EULA to be
accepted first (`409 eula_required` otherwise). `409` once setup is complete.
Returns the session body and sets the cookie. Rate limited. Creating the
owner finishes the deferred startup — no restart needed.

### `POST /api/login` 🔓

`{ "username": "...", "password": "..." }`. Rate limited per IP and per
IP+username. Returns the session body and sets the `pm_session` cookie.

### `POST /api/logout` 🔒

Deletes the session, closes its live streams, clears the cookie. `204`.

### `POST /api/session/password` 🔒

`{ "currentPassword": "...", "newPassword": "..." }` — self-service password
change for the signed-in account. Verifies the current password, rejects the
same password, updates the hash and **closes every other session** for the
account. `204`; `400` on a wrong current password or an invalid new one
(10–200 characters). The owner uses this — staff management can never touch
the owner account.

## Server

### `GET /api/server/status` 🔒

```json
{
  "serverName": "Paper", "minecraftVersion": "26.3", "version": "26.3-278-…",
  "bukkitVersion": "…", "motd": "…", "onlineMode": false, "whitelist": false,
  "onlinePlayers": 1, "maxPlayers": 20, "peakPlayers": 13, "tps": 20.0,
  "uptimeSeconds": 1234, "pluginVersion": "2.0.0", "timestamp": 1798472429000
}
```

### `PUT /api/server/whitelist` 🔒 · `…moderation.whitelist`

`{ "enabled": true }` — toggles the server whitelist, publishes a
`server.status` event. `204`.

### `GET /api/items` 🔒

Item catalog built live from the server's `Registry.MATERIAL` (non-air,
item-only, non-legacy materials; there are no per-item permissions because
this only lists materials). Returns:

```json
{
  "items": [
    { "id": "minecraft:diamond", "label": "Diamond", "file": "minecraft__diamond.png" }
  ]
}
```

Sorted case-insensitively by `label`, then `id`. `file` is the base icon
name; component-specific variants (coloured potions) are selected
server-side when rendering item descriptions. The pickers use this catalog
instead of a static list.

### Static icons

`GET /icons/{file}` serves runtime-extracted item icons (PNG) from the
plugin's assets directory. Single path segment only — nested paths,
traversal and NUL bytes are rejected with `404`; missing files are `404`.
Icons use `Cache-Control: public, max-age=86400`; `index.json` is `no-cache`.
This route is public so the panel frontend can load icons without cookies;
icons are not per-player data.

## Players

### `GET /api/players` 🔒

Query: `filter` (`all|online|offline|banned|whitelisted|operators`), `q`
(name/UUID search, ≤64 chars), `page`, `pageSize` (1–100).
Returns `{ items, page, pageSize, total, totalPages, counts }`.

### `GET /api/players/{uuid}` 🔒

Profile: name, uuid, online, ping, op, whitelisted, banned, playtime seconds,
first/last seen. Invalid UUIDs are `404`, never `500`.

### `GET /api/players/{uuid}/head` 🔒 · `GET /api/players/{uuid}/skin` 🔒

PNG head (8×8 face crop) and full skin for the 3D model — cached skins or
deterministic placeholders. `Cache-Control` + ETag/`If-None-Match` supported.

### `GET /api/players/{uuid}/equipment` 🔒 · `…inventory.view`

What the player wears and holds (v2.3):

```json
{
  "online": false,
  "source": "snapshot",
  "capturedAt": 1798472429000,
  "slots": {
    "helmet":     { "material": "minecraft:diamond_helmet", "label": "Diamond Helmet", "amount": 1, "icon": "minecraft__diamond_helmet.png", "damage": 0, "maxDamage": 364, "unbreakable": false },
    "chestplate": null,
    "leggings":   null,
    "boots":      null,
    "mainHand":   null,
    "offHand":    null
  }
}
```

Online players are read live; offline players fall back to their latest
snapshot — including the held hotbar slot captured since v2.3 (older
snapshots report `mainHand: null` rather than guessing). Pending offline
edits are overlaid, exactly like the inventory view. The 3D model renders
this payload: armor shells per material, the real held-item icon in hand,
and animated elytra wings when an elytra is equipped.

## Moderation

| Method & path | Permission | Body | Success |
| --- | --- | --- | --- |
| `POST /api/players/{uuid}/kick` | `…moderation.kick` | `{reason}` | `204` |
| `POST /api/players/{uuid}/warn` | `…moderation.warn` | `{reason}` | `200` punishment |
| `POST /api/players/{uuid}/mute` | `…moderation.mute` | `{reason, durationMinutes?}` | `200` punishment |
| `DELETE /api/players/{uuid}/mute` | `…moderation.mute` | — | `204` |
| `POST /api/players/{uuid}/ban` | `…moderation.ban` | `{reason, durationMinutes?}` | `200` punishment |
| `POST /api/players/{uuid}/ipban` | `…moderation.ipban` | `{reason}` | `204` |
| `POST /api/players/{uuid}/pardon` | `…moderation.pardon` | — | `204` |
| `POST /api/players/{uuid}/operator` | `…moderation.op` | `{operator: bool}` | `204` |
| `POST /api/players/{uuid}/whitelist` | `…moderation.whitelist` | `{whitelisted: bool}` | `204` |
| `POST /api/players/{uuid}/notes` | `…moderation.notes` | `{body}` (≤2000) | `201` note |
| `DELETE /api/notes/{id}` | `…moderation.notes` | — | `204` |
| `POST /api/punishments/{id}/revoke` | per type | — | `204` |

Reads — all require `…moderation.view`:

- `GET /api/players/{uuid}/punishments` — full history.
- `GET /api/players/{uuid}/notes` — notes, newest first.
- `GET /api/players/{uuid}/ip` — `{ "ip": "…" | null }` last recorded address.
- `GET /api/moderation/active` — all active punishments.
- `GET /api/audit` — query `target`, `action`, `page`, `pageSize`.
- `GET /api/audit/export?format=csv|json&target=&action=&limit=` — downloads
  the full filtered log (≤ `limit` rows, default 5000). `csv` answers with a
  `text/csv` attachment (`playermanager-audit.csv`); `json` with a JSON array.

A valid session alone is **not** enough for these — a zero-permission role
gets `403`.

### Punishment object

```json
{
  "id": 3, "type": "TEMP_BAN", "typeLabel": "Temporary ban",
  "targetUuid": "…", "targetName": "Alice", "reason": "griefing",
  "staffAccountId": 1, "staffName": "aloramia",
  "createdAt": 1798474667402, "expiresAt": 1798478267402,
  "state": "ACTIVE", "revokedAt": null, "revokedBy": null
}
```

`type` ∈ `BAN | TEMP_BAN | IP_BAN | MUTE | WARN`; `state` ∈ `ACTIVE | EXPIRED | REVOKED`.

## Player actions

Each endpoint validates input, runs online mutations on the main thread
(10s timeout) and audits `action.<name>`. Offline requests queue (except
kill) and replay on next join.

| Method & path | Permission | Body |
| --- | --- | --- |
| `POST …/actions/message` | `…actions.message` | `{message}` 1–500 |
| `POST …/actions/teleport` | `…actions.teleport` | `{mode:"spawn"}` or `{mode:"coordinates", x, y, z, world?}` + optional `yaw`, `pitch` |
| `POST …/actions/gamemode` | `…actions.gamemode` | `{gamemode}` |
| `POST …/actions/kill` | `…actions.kill` | — (online only, else `409`) |
| `POST …/actions/heal` · `…/feed` | `…actions.heal` / `.feed` | — |
| `POST …/actions/give` | `…actions.give` | `{item, amount?}` 1–2304 |
| `POST`/`DELETE …/actions/effects` | `…actions.effects` | `{effect, durationSeconds?, amplifier?, ambient?, particles?}` |
| `POST …/actions/vitals` | `…actions.vitals` | ≥1 of `{health, food, xpLevel}` |
| `POST …/actions/inventory/clear` | `…actions.inventory` | — |
| `POST …/actions/wipe` | `…actions.wipe` | `{confirmName}` = player name |
| `POST …/actions/stats/reset` | `…actions.stats.reset` | — |
| `POST …/actions/advancements/reset` | `…actions.advancements.reset` | — |
| `DELETE /api/actions/pending/{id}` | permission of that action | — |

### Outcome shape

```json
{ "queued": false, "action": "give", "summary": "Give 5 × Diamond",
  "pendingId": null, "backupId": null }
```

`backupId` is present for `wipe`, `stats.reset`, `advancements.reset`.

### `GET /api/players/{uuid}/actions` 🔒 · `…moderation.view`

Action context: `online`, `pending` (queued actions with sanitized payloads,
actor, time), `worlds`, `effects` catalog, and `live` (health, food, XP,
game mode, position, active effects) while online.

## Backups & restore

Destructive actions (`wipe`, `stats.reset`, `advancements.reset`, and a
restore itself) snapshot the player first; the list below is every snapshot
stored for one player. All require `playermanager.actions.restore`.

- `GET /api/players/{uuid}/backups` — `{ backups: [{ id, kind, actorName,
  createdAt, status, hasFile }] }`, newest first. `hasFile` is false when
  the snapshot file has gone missing from disk.
- `POST /api/players/{uuid}/backups/{id}/restore` — applies a version-2
  snapshot: inventory, armor, off-hand, ender chest, game mode, position,
  vitals, potion effects, advancements and the kills/deaths statistics.
  Aggregate per-material counters (blocks mined, distance, items, mob
  kills) cannot be written back through the server API and are left
  untouched. A fresh pre-restore backup is taken first, so the restore
  itself is undoable. Online players restore immediately (`200`); offline
  players queue (`202`).

Backup kinds: `wipe`, `stats.reset`, `advancements.reset`, `restore`.
Retention is configurable (`backups.retention-days`, default 30).

## Inventory

`GET /api/players/{uuid}/inventory` — `…inventory.view`. Tabs
(`inventory` 0–35, `armor` 0–3, `offhand`, `enderChest` 0–26), item catalog,
3D model descriptor, `source` (`live|snapshot|empty`), `queuedCount`.

Mutations — `…inventory.edit`:

| Method & path | Body |
| --- | --- |
| `PUT /inventory/{tab}/{slot}` | `{material, amount?, enchantments?, trimPattern?, trimMaterial?}` |
| `DELETE /inventory/{tab}/{slot}` | — |
| `POST /inventory/{tab}/clear` | — |
| `POST /inventory/{tab}/{slot}/enchantments` | `{ "enchantments": { "minecraft:sharpness": 5 } }` |
| `POST /inventory/{tab}/{slot}/trim` | `{ "pattern": "minecraft:coast", "material": "minecraft:gold" }` |
| `POST /inventory/replace` | `{ "from", "to", "tabs"? }` |

Offline requests queue and return `202`. Enchantments/trims validated against
item type and registries.

## Stats

`…stats.view` for all of these:

- `GET /api/players/{uuid}/stats` — counters, K/D, position, spawn,
  advancements, `source`, `queued` flags.
- `GET /api/players/{uuid}/playtime-history?days=` — daily playtime for the
  last `days` days (1–365, default 30): sessions are attributed to the day
  they started, open sessions clip to now, and missing days are zero-filled.
  `{ days: [{ day: "YYYY-MM-DD", seconds }] }`.
- `GET /api/stats/leaderboards?metric=&limit=` — metric ∈ `kills | kd |
  mob_kills | deaths | blocks_mined | distance | items_used |
  items_picked_up | advancements`; limit 1–100 (default 25).

## API tokens

Bearer tokens for scripts and integrations. A token can never hold more
permissions than its creator, and `*` can only be issued by a holder of `*`.
Only the token hash is stored — the raw value is shown **once**, at creation.
All endpoints here require `playermanager.staff.manage`.

| Method & path | Body |
| --- | --- |
| `GET /api/tokens?revoked=` | — |
| `POST /api/tokens` | `{name, permissions[], expiresDays?}` (`null`/`0` = no expiry, 1–365 otherwise) |
| `DELETE /api/tokens/{id}` | — |
| `GET /api/staff/permission-catalog` | — |

`GET /api/tokens` lists token metadata (never the hash or raw value):
`id`, `name`, `permissions`, `createdBy`, `createdAt`, `lastUsedAt`,
`lastUsedIp`, `expiresAt`, `revokedAt`, `revokedBy`. `?revoked=1` includes
revoked tokens. `POST /api/tokens` answers `201` with `{ token, rawToken }` —
`rawToken` appears in this response only. Token usage is recorded at most
once per minute (touch throttling). Revoking returns `204`; subsequent
bearer calls fail with `401`.

`GET /api/staff/permission-catalog` returns the permission surface grouped
for pickers (`{ groups: [{ name, permissions: [{ key, label }] }] }`); it
also feeds the panel's role editor.

## Security

Owner-only (`*`). `GET /api/security/overview` returns the live session
table (`sessions`, each marked `isCurrent`), and the tail of failed sign-in
attempts (`failures`, each `{ id, createdAt, username, ip }`).

- `DELETE /api/security/sessions/{id}` — revoke any session except your own
  (`204`); the owning account stays signed in elsewhere unless you revoke
  those too.

## Staff

All require `playermanager.staff.manage`.

| Method & path | Body |
| --- | --- |
| `GET /api/staff` | — |
| `POST /api/staff` | `{username, password, displayName, role}` |
| `PUT /api/staff/{id}` | `{displayName, role, disabled}` |
| `DELETE /api/staff/{id}` | — (`204`) |
| `POST /api/staff/{id}/password` | `{password}` |
| `GET /api/staff/roles` | — |
| `POST /api/staff/roles` | `{name, permissions[]}` |
| `PUT /api/staff/roles/{id}` | `{name, permissions[]}` |
| `DELETE /api/staff/roles/{id}` | — (`204`) |

Rules: role name `owner` is reserved; permissions must start with
`playermanager.` or be `*`; the owner account cannot be updated, deleted or
password-reset here (`400`); roles in use cannot be deleted (`400`); renaming
a role follows assigned accounts.

## Reports

`…moderation.view` for both.

- `GET /api/reports?status=OPEN|RESOLVED|all&page=&pageSize=` →
  `{ items, page, pageSize, total, totalPages }`.
- `POST /api/reports/{id}/resolve` → `{ "ok": true }`; resolves only if still
  open.

## Live

- `GET /api/live/chat?after=&limit=&q=` — `…moderation.view`. Returns
  `{ messages: [{ id, playerUuid, playerName, message, createdAt }] }`.
  When `q` is set (≤64 chars), it searches history instead of streaming
  from `after`; the response includes `query`. Wildcards in `q` are
  escaped, so `%` and `_` match literally.
- `POST /api/live/console` — `{command}` (1–500). Requires
  `playermanager.console` **and** `console.enabled`; otherwise
  `403 console_disabled` or `403 permission_denied`. Runs on the main thread
  (10s timeout); returns `{ "ok": bool, "command": "…" }`.

## Server-Sent Events

`GET /api/events` 🔒 — `text/event-stream`, max 64 subscribers, keepalives
every 15s. Events: `connected`, `server.status`, `players.changed`,
`chat.message`, `report.created`, `report.resolved`, `audit.entry`.
`audit.entry` fires whenever the panel writes an audit record; the payload
matches the audit object returned by `GET /api/audit`.

## Logs

Optional, requires [CoreProtect](LOGS.md) v24+ on the server; without it every
route below responds `200` with `available: false` (the panel hides the tab).

- `GET /api/logs/status` 🔒 — availability, visible types, page config:
  `{ available: bool, types: [{ id, label, sensitive, visible }], sensitiveVisible: bool, hours: { default, max }, pageSize: int }`.
  Types with `visible: false` are filtered by your permissions.
- `GET /api/logs?type=blocks&player=Notch&hours=24&page=1` 🔒 · `…logs.view`.
  `type` is one of `blocks | containers | items | inventory | commands | chat | sessions`;
  `commands`/`chat`/`sessions` additionally require `…logs.sensitive` or a role in
  `coreprotect.sensitive-roles`. `hours` defaults to `coreprotect.default-hours`
  (clamped to `max-hours`); `player` is an exact username; `page` is 1-based with no totals (`hasMore` signals another page).
  Returns
  `{ available: bool, type, player, hours, page, pageSize, hasMore, items: [ { time, player, action, world, x, y, z, detail, rolledBack } ], exportUrl }`.
  `time` is epoch milliseconds; `GET /api/logs/export.csv?...(global)` downloads the same slice (≤5000 rows) as
  `text/csv` with `Content-Disposition: attachment`.
- Errors: `400 unknown_log_type` on an unknown `type`, `403 permission_denied`
  without `playermanager.logs.view` (or for sensitive types without sensitive access).

## Integrations, economy & settings (v2.2)

Optional integrations answer `available: false` with a `reason` when their
host plugin is missing — never an error. The panel hides the related cards.

### Economy (Vault)

- `GET /api/players/{uuid}/economy` 🔒 · `…economy.view` —
  `{ available, balance, currency, backend }` or `{ available: false, reason }`.
  Works for offline players through the provider.
- `POST /api/players/{uuid}/actions/economy` 🔒 · `…actions.economy` —
  `{ "op": "give" | "take", "amount": n }`. Vault has no set-balance
  operation, so `set` is rejected. Validated (positive, finite, ≤
  `economy.max-amount`; take capped at the current balance), executed
  immediately, and audit-logged as `action.economy.give` / `.take` with
  before/after balances. Returns `{ op, amount, balance, currency }`.
  Provider rejections surface as `409 economy_error`; integration off as
  `409 economy_unavailable`.

### LuckPerms

- `GET /api/players/{uuid}/luckperms` 🔒 · `…luckperms.view` —
  `{ available, backend, known, primary, groups: [{ name, primary }] }`
  (explicit plus inherited groups, primary first). Read-only, always.

### Skin history

- `GET /api/players/{uuid}/skin-history` 🔒 · `…moderation.view` —
  `{ enabled, entries: [{ id, model, source, firstSeenAt, lastSeenAt, current }] }`,
  newest first. `source` is `skinsrestorer` or `mojang`.

### Integrations status

- `GET /api/integrations` 🔒 (any authenticated session) —
  `{ integrations: [{ id, name, feature, available, version?, reason? }] }`
  for CoreProtect, Vault, LuckPerms and SkinsRestorer. Rendered on the
  Security page.

### Settings (owner-only)

- `GET /api/settings` 🔒 owner — `{ groups: [{ id, label, subtitle?, items:
  [{ key, label, help, type, value, choices?, min?, max? }] }], eulaUrl }`.
  Types: `bool`, `choice`, `number`, `text`, `bind`, `list`, `eula`.
- `PUT /api/settings` 🔒 owner + CSRF — `{ "values": { key: value, … },
  "acceptEula": bool }`. Every value is validated before anything is
  written; writes go to `config.yml` in place (comments preserved) and apply
  on restart. Enabling `assets.accept-download` requires `acceptEula: true`
  and is audit-logged as `security.eula_accept`. Audited as
  `settings.update` with before/after values.
- `GET /api/settings/about` 🔒 owner — plugin + server info (versions, Java,
  online mode, links).
- `GET /api/settings/changelog` 🔒 owner — `{ text }` (bundled changelog).
- `GET /api/settings/plugin-logs` 🔒 owner — `{ entries: [{ timeMillis,
  level, message }] }`, the in-memory tail of the plugin's own log output.

### First-run wizard

Setup-code-gated; only answers while setup is incomplete (`409 not_in_setup`
afterwards). Mutations need the `pm_setup` cookie plus its `X-CSRF-Token`.

- `POST /api/wizard/unlock` 🔓 — `{ "code": "XXXXX-XXXXX" }`; a signed-in
  owner session unlocks without a code (the EULA-re-acceptance case). Rate
  limited per IP. Returns `{ ok, csrfToken, state }` and sets `pm_setup`.
- `GET /api/wizard/state` — `{ …state, csrfToken? }`.
- `POST /api/wizard/eula` + CSRF — `{ "accepted": true }`; writes
  `assets.accept-download: true` to `config.yml`, audited. `false` or a
  missing flag is rejected.
- `POST /api/wizard/assets` + CSRF — starts the client-jar download / icon
  extraction (idempotent; retries after failure). Requires EULA acceptance.
- `GET /api/wizard/assets/status` —
  `{ phase: idle|downloading|extracting|done|failed, downloadedBytes,
  totalBytes, extractedIcons, error, done }` — poll for the wizard's live
  progress bar.

## Examples

```bash
# Log in and grab the CSRF token
curl -c jar.txt -H 'Content-Type: application/json' \
  -d '{"username":"aloramia","password":"…"}' \
  http://127.0.0.1:8080/api/login

CSRF=$(python3 -c "import json;print(json.load(open('/dev/stdin'))['csrfToken'])" <<< "$(curl -b jar.txt http://127.0.0.1:8080/api/session)")

# List online players
curl -b jar.txt 'http://127.0.0.1:8080/api/players?filter=online'

# Temporarily ban someone for 1 day
curl -b jar.txt -X POST -H 'Content-Type: application/json' \
  -H "X-CSRF-Token: $CSRF" \
  -d '{"reason":"griefing","durationMinutes":1440}' \
  http://127.0.0.1:8080/api/players/<uuid>/ban

# Create an API token (scopes are a subset of your own)
curl -b jar.txt -X POST -H 'Content-Type: application/json' \
  -H "X-CSRF-Token: $CSRF" \
  -d '{"name":"status page","permissions":["playermanager.moderation.view"],"expiresDays":null}' \
  http://127.0.0.1:8080/api/tokens

# Use it from a script — no cookie, no CSRF header needed
curl -H "Authorization: Bearer pmf_…" \
  'http://127.0.0.1:8080/api/live/chat?after=0&limit=10'
```

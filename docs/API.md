# HTTP API

The panel's JSON API. Base URL is the panel bind address (default
`http://127.0.0.1:8080`). All responses are JSON unless noted.

## Conventions

- **Auth** — a `pm_session` HttpOnly cookie. Endpoints marked 🔒 need a valid
  session, otherwise `401`.
- **CSRF** — every mutating request (POST/PUT/DELETE) must send the session's
  `X-CSRF-Token` header, otherwise `403 csrf_invalid`. The token comes from
  `POST /api/login` or `GET /api/session`.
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
  "version": "1.1.1",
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
  "consoleEnabled": true
}
```

`consoleEnabled` appears only for authenticated sessions. When not
authenticated, `account` and `csrfToken` are `null` and a stale cookie is
cleared.

### `POST /api/setup` 🔓 (first run only)

`{ "code": "XXXXX-XXXXX", "username": "...", "password": "...", "confirmPassword": "..." }`
— creates the owner account with the one-time console code. `409` once setup
is complete. Returns the session body and sets the cookie. Rate limited.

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
  "uptimeSeconds": 1234, "pluginVersion": "1.1.1", "timestamp": 1798472429000
}
```

### `PUT /api/server/whitelist` 🔒 · `…moderation.whitelist`

`{ "enabled": true }` — toggles the server whitelist, publishes a
`server.status` event. `204`.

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

`…stats.view` for both:

- `GET /api/players/{uuid}/stats` — counters, K/D, position, spawn,
  advancements, `source`, `queued` flags.
- `GET /api/stats/leaderboards?metric=&limit=` — metric ∈ `kills | kd |
  mob_kills | deaths | blocks_mined | distance | items_used |
  items_picked_up | advancements`; limit 1–100 (default 25).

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

- `GET /api/live/chat?after=&limit=` — `…moderation.view`. Returns
  `{ messages: [{ id, playerUuid, playerName, message, createdAt }] }`.
- `POST /api/live/console` — `{command}` (1–500). Requires
  `playermanager.console` **and** `console.enabled`; otherwise
  `403 console_disabled` or `403 permission_denied`. Runs on the main thread
  (10s timeout); returns `{ "ok": bool, "command": "…" }`.

## Server-Sent Events

`GET /api/events` 🔒 — `text/event-stream`, max 64 subscribers, keepalives
every 15s. Events: `connected`, `server.status`, `players.changed`,
`chat.message`, `report.created`, `report.resolved`.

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
```
# HTTP API

The panel's JSON API. Base URL is the panel bind address (default
`http://127.0.0.1:8080`). All responses are JSON unless noted.

## Conventions

- **Auth**: a `pm_session` HttpOnly cookie. Endpoints marked 🔒 require a valid
  session; otherwise `401`.
- **CSRF**: every mutating request (POST/PUT/DELETE) must send the session's
  `X-CSRF-Token` header, otherwise `403 csrf_invalid`. The token is returned by
  `POST /api/login` and `GET /api/session`.
- **Errors**: `{ "error": { "code": "...", "message": "..." } }` with a matching
  HTTP status (`400` bad input, `401` unauthenticated, `403` forbidden/CSRF,
  `404` not found, `409` conflict, `429` rate limited, `5xx` server error).
- **Accepted**: actions for offline players return `202` with `queued: true`
  and a `pendingId`; the same action returns `200` with `queued: false` when
  applied immediately to an online player.
- **Time**: timestamps are epoch milliseconds.

## Session

### `GET /api/session`

Public. Returns current session state.

```json
{
  "setupRequired": false,
  "version": "0.3.0",
  "authenticated": true,
  "account": {
    "id": 1,
    "username": "aloramia",
    "displayName": "aloramia",
    "role": "owner",
    "permissions": ["*"],
    "lastLoginAt": 1798472429000
  },
  "csrfToken": "…"
}
```

When not authenticated, `account` and `csrfToken` are `null`.

### `POST /api/setup` 🔓 (first run only)

Body: `{ "code": "XXXXX-XXXXX", "username": "...", "password": "...", "confirmPassword": "..." }`.
Creates the owner account using the one-time code printed to the console.
`409` if setup is already complete. Returns the session body and sets the cookie.

### `POST /api/login` 🔓

Body: `{ "username": "...", "password": "..." }`. Rate limited per IP and per
account. Returns the session body (`authenticated`, `account`, `csrfToken`,
`version`, `setupRequired`) and sets the `pm_session` cookie.

### `POST /api/logout` 🔒

Deletes the session and clears the cookie. `204`.

## Server

### `GET /api/server/status` 🔒

```json
{
  "serverName": "...",
  "minecraftVersion": "1.21.x",
  "version": "26.3-278-…",
  "bukkitVersion": "...",
  "motd": "...",
  "onlineMode": false,
  "whitelist": false,
  "onlinePlayers": 0,
  "maxPlayers": 20,
  "peakPlayers": 3,
  "tps": 20.0,
  "uptimeSeconds": 1234,
  "pluginVersion": "0.3.0",
  "timestamp": 1798472429000
}
```

### `PUT /api/server/whitelist` 🔒 · perm `playermanager.moderation.whitelist`

Body: `{ "enabled": true }`. Toggles the server whitelist and publishes a
`server.status` event. `204`.

## Players

### `GET /api/players` 🔒

Query: `filter` (`all|online|offline|banned|whitelisted|operators`), `q`
(name/UUID search, max 64 chars), `page`, `pageSize` (1–100).
Returns `{ items: [...], page, pageSize, total, totalPages }`.

### `GET /api/players/{uuid}` 🔒

Full profile: name, uuid, online, ping, op, whitelisted, banned, playtime
seconds, first/last seen.

### `GET /api/players/{uuid}/head` 🔒

PNG player head (skin-cached, or a generated placeholder). Cached with
`Cache-Control`.

## Moderation

All moderation endpoints require a session and the matching permission; the
owner role (`*`) has all of them.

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
| `POST /api/players/{uuid}/notes` | `…moderation.notes` | `{body}` | `201` note |
| `DELETE /api/notes/{id}` | `…moderation.notes` | — | `204` |
| `POST /api/punishments/{id}/revoke` | per type | — | `204` |

Reads:

- `GET /api/players/{uuid}/punishments` — full punishment history.
- `GET /api/players/{uuid}/notes` — staff notes (newest first).
- `GET /api/players/{uuid}/ip` — `{ "ip": "…" | null }` last recorded address.
- `GET /api/moderation/active` — all currently active punishments.
- `GET /api/audit` — query `target`, `action`, `page`, `pageSize`. Returns
  `{ items, page, pageSize, total, totalPages }`.

### Punishment object

```json
{
  "id": 3,
  "type": "TEMP_BAN",
  "typeLabel": "Temporary ban",
  "targetUuid": "…",
  "targetName": "Alice",
  "reason": "griefing",
  "staffAccountId": 1,
  "staffName": "aloramia",
  "createdAt": 1798474667402,
  "expiresAt": 1798478267402,
  "state": "ACTIVE",
  "revokedAt": null,
  "revokedBy": null
}
```

`type` ∈ `BAN | TEMP_BAN | IP_BAN | MUTE | WARN`; `state` ∈
`ACTIVE | EXPIRED | REVOKED`.

### Note object

```json
{ "id": 1, "targetUuid": "…", "authorName": "aloramia", "body": "…", "createdAt": 1798472430042 }
```

### Audit entry

```json
{
  "id": 1,
  "createdAt": 1798472430034,
  "actorName": "aloramia",
  "action": "moderation.warn",
  "targetUuid": "…",
  "targetName": "Alice",
  "detail": { "reason": "…", "punishmentId": 1 }
}
```

## Player actions

All action endpoints require a session and the matching permission; the owner
role (`*`) has all of them. Each action validates input, runs online mutations
on the Paper main thread and writes an `action.<name>` audit entry. Offline
requests for every action except `kill` are queued in `pending_actions` and
replayed in order on the player's next join.

| Method & path | Permission | Body | Applied / queued |
| --- | --- | --- | --- |
| `POST /api/players/{uuid}/actions/message` | `…actions.message` | `{message}` (1–500 chars) | `200` / `202` |
| `POST /api/players/{uuid}/actions/teleport` | `…actions.teleport` | `{mode:"spawn"}` or `{mode:"coordinates", x, y, z, world?}` (+ optional `yaw`, `pitch`) | `200` / `202` |
| `POST /api/players/{uuid}/actions/gamemode` | `…actions.gamemode` | `{gamemode: "survival"\|"creative"\|"adventure"\|"spectator"}` | `200` / `202` |
| `POST /api/players/{uuid}/actions/kill` | `…actions.kill` | — | `200` (online only, `409` offline) |
| `POST /api/players/{uuid}/actions/heal` | `…actions.heal` | — | `200` / `202` |
| `POST /api/players/{uuid}/actions/feed` | `…actions.feed` | — | `200` / `202` |
| `POST /api/players/{uuid}/actions/give` | `…actions.give` | `{item, amount?}` (1–2304) | `200` / `202` |
| `POST /api/players/{uuid}/actions/effects` | `…actions.effects` | `{effect, durationSeconds?, amplifier?, ambient?, particles?}` | `200` / `202` |
| `DELETE /api/players/{uuid}/actions/effects` | `…actions.effects` | — | `200` / `202` |
| `POST /api/players/{uuid}/actions/vitals` | `…actions.vitals` | at least one of `{health, food, xpLevel}` | `200` / `202` |
| `POST /api/players/{uuid}/actions/inventory/clear` | `…actions.inventory` | — | `200` / `202` |
| `POST /api/players/{uuid}/actions/wipe` | `…actions.wipe` | `{confirmName}` equal to the player's name | `200` / `202` |
| `DELETE /api/actions/pending/{id}` | permission for that action | — | `204` |

### Action outcome

```json
{
  "queued": false,
  "action": "give",
  "summary": "Give 5 × Diamond",
  "pendingId": null,
  "backupId": null
}
```

`pendingId` is present when queued. `backupId` is present for wipe (online and
queued); the backup row is created at request time and, for queued wipes, the
snapshot is written just before the wipe runs on join.

`action` ∈ `message | teleport | gamemode | kill | heal | feed | give |
effects.add | effects.clear | vitals | inventory.clear | wipe`.

### Action context

`GET /api/players/{uuid}/actions` returns everything the profile panel needs:

```json
{
  "online": false,
  "pending": [
    {
      "id": 12,
      "action": "teleport",
      "summary": "Teleport to 25, -55, 30 in world",
      "payload": { "mode": "coordinates", "world": "world", "x": 25.0, "y": -55.0, "z": 30.0 },
      "actorName": "aloramia",
      "createdAt": 1798514897433
    }
  ],
  "worlds": ["world", "world_nether", "world_the_end"],
  "effects": ["minecraft:absorption", "…"],
  "live": null
}
```

`live` is present only while the player is online and contains `health`,
`maxHealth`, `food`, `saturation`, `xpLevel`, `xpProgress`, `gameMode`,
`world`, `x`, `y`, `z` and `effects` (with `effect`, `amplifier`, `duration`).

### Wipe

`POST .../actions/wipe` requires `confirmName` to match the target's name
(trimmed, case-insensitive) or returns `400`. It clears inventory/armor/
off-hand/ender chest/effects/XP, resets health/hunger/statistics/advancements,
teleports to the overworld spawn and keeps account, punishments, notes,
whitelist and operator status. A gzipped JSON backup snapshot under
`plugins/PlayerManager-Free/backups/` is written before any change; the
response includes its `backupId`.

### Action/audit entries

Action audit rows use `action.<action>` (for example `action.give`,
`action.effects.add`, `action.wipe`) or `action.pending.cancel`, with detail
containing the sanitized payload plus `queued`, `pendingId`/`backupId` where
applicable. Pending replay outcomes are stored on the `pending_actions` row
(`status` = `APPLIED` or `FAILED`, with `error` on failure).

## Server-Sent Events

### `GET /api/events` 🔒

Text/event-stream. Events published so far:

- `server.status` — the full status object (emitted on capture and on
  whitelist changes).
- `players` — roster change notifications.

The frontend falls back to polling if the stream cannot be established.

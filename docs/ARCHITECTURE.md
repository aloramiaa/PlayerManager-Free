# Architecture

PlayerManager-Free is a single Paper plugin that embeds a private web panel.
There is no NMS, no reflection into server internals and no direct `.dat`
editing — everything goes through the Paper API.

## Runtime shape

```
Paper 26.3
 └── PlayerManagerPlugin (lifecycle, wiring, schedulers)
      ├── config/PluginConfig        parsed config.yml with sane defaults
      ├── db/Database                SQLite (WAL), serialized writes, migrations
      ├── auth/                      accounts, PBKDF2, sessions, setup codes,
      │                              rate limiting, session contexts
      ├── player/PlayerDirectory     known players, online/offline merge,
      │                              playtime, first/last seen, sessions
      ├── server/ServerStatusService periodic status capture (TPS, counts,
      │                              uptime, whitelist flag, peak tracking)
      ├── skin/SkinService           Mojang skin fetch + on-disk cache,
      │                              placeholder heads offline
      ├── moderation/                punishments, notes, audit, IP tracking,
      │                              validation rules, enforcement listener
      ├── actions/ActionRules        pure action validation + summaries +
      │                              permission/offline mapping
      ├── actions/ActionService      immediate online apply, offline queue,
      │                              replay on join, action context
      ├── actions/PendingActionService  pending_actions storage
      ├── actions/PlayerBackupService   gzipped JSON snapshots + backups index
      ├── actions/ActionListener     replays queued actions after PlayerJoin
      └── web/                       JDK HttpServer on virtual threads
           ├── WebServer             request routing, static assets, security
           ├── Router                path/method registration + path params
           ├── RequestContext        cookies, JSON body, query, CSRF
           ├── Response / Json / ApiException
           ├── LiveEvents            SSE hub (server.status, players, …)
           ├── ApiRoutes             auth, status, players, heads, events
           ├── ModerationRoutes      moderation + audit + whitelist endpoints
           └── ActionRoutes          player action endpoints
```

The frontend lives in `src/main/resources/web/` and is served straight from the
jar: plain ES modules, one CSS file, inline SVG icons. No CDN, no build step,
no telemetry.

## Threading model

- Web handlers run on virtual threads and never block the Paper main thread.
- Anything that touches the Bukkit API is marshalled to the main thread
  (`ModerationService.onMainThread` / `ActionService.callOnMainThread`, a
  CompletableFuture with a 10s timeout that propagates `ApiException` back to
  the HTTP layer).
- Queued offline actions are replayed one tick after `PlayerJoinEvent` on the
  main thread, in request order, and resolved to `APPLIED` or `FAILED`.
- SQLite runs in WAL mode; all writes are serialized through `db/Database` so
  concurrent web requests cannot interleave statements.
- Status is captured on a 1s repeating task; playtime is checkpointed
  periodically and on quit/shutdown.

## Request pipeline

Every authenticated mutation follows the same path:

1. `WebServer` resolves the route, checks the session cookie and the
   `X-CSRF-Token` header (CSRF token is bound to the session).
2. The handler deserializes a small record request body and calls a service.
3. The service validates input (`ModerationRules`, `ActionRules` and
   friends), checks the account permission (`Permissions`), performs the work
   (main thread where Bukkit is involved), captures a backup where applicable
   (wipe), writes an audit entry and publishes an event.
4. Responses are JSON records; `204` for fire-and-forget actions, `202` with
   `queued: true` for offline actions accepted into the queue, `200/201` with
   the created/updated body otherwise.

Hiding a control in the UI is never the security boundary — every endpoint
re-checks permissions server-side.

## Data model (SQLite, versioned migrations)

| Table | Purpose |
| --- | --- |
| `accounts` | panel users, PBKDF2 hash, owner flag |
| `web_sessions` | hashed session tokens, expiry |
| `meta` | key/value state (setup done, peak players, schema version) |
| `players` | first/last seen, playtime, display name |
| `player_sessions` | join/leave sessions for history |
| `player_ips` | last address observed per player (IP ban matching) |
| `punishments` | BAN / TEMP_BAN / IP_BAN / MUTE / WARN with state machine |
| `staff_notes` | private per-player notes |
| `audit_log` | append-only record of every admin action |
| `pending_actions` | queued offline actions with payload, actor and resolution state |
| `backups` | index of gzipped player snapshot files (`queued` / `ready` / `failed` / `cancelled`) |

Migrations live in `src/main/resources/db/migrations/` (`V1__initial.sql`,
`V2__moderation.sql`, `V3__actions.sql`) and are applied in order on startup.

## Punishment model

- Keyed by **UUID**, not name — renaming cannot dodge a ban. Bans are also
  written to Paper's profile ban list so vanilla tooling sees them.
- State machine: `ACTIVE` → `EXPIRED` (temporary, past `expires_at`) or
  `REVOKED` (pardon/revoke). History is never deleted.
- `Punishment.blocksJoin(now)` decides pre-login enforcement; mutes are checked
  per chat event through `PunishmentService.isMuted`.
- IP bans match the connecting address against `player_ips` — only addresses
  this plugin actually observed — and mirror into the vanilla IP ban list when
  an address is known.

## Player actions model

- `ActionRules` is pure: validation, normalized payloads, summaries,
  permission mapping, audit names and offline eligibility (everything except
  `kill` can be queued).
- `ActionService` owns both paths. Online actions run on the main thread,
  create a backup for wipe before mutating, audit the result and publish a
  roster refresh. Offline actions create an optional backup placeholder, store
  a `PENDING` row and return `202`; on join the listener schedules
  `applyPending` one tick later.
- `PlayerBackupService` captures location, gamemode, vitals, inventory/ender
  chest slots (Base64 `ItemStack.serializeAsBytes()`) and active effects into
  gzipped JSON under `plugins/PlayerManager-Free/backups/`, indexed by the
  `backups` table. Snapshots are written on the main thread immediately before
  a wipe runs.
- Wipe resets player data through the Paper API (not `.dat` files), keeps
  account/punishments/notes/whitelist/operator status, respawns a dead player
  first so the teleport to overworld spawn lands, and works both online and
  queued for next join. Full design notes live in `docs/ACTIONS.md`.

## Packaging

`./gradlew build` produces one shaded jar:
`build/libs/PlayerManager-Free-<version>.jar` containing the plugin classes,
Gson, sqlite-jdbc, the web assets and all 1,920 icons from `icon-exports-x32/`
(see `build.gradle.kts` for the icon indexing step).

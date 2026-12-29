# Moderation (Stage 2)

Design notes for the moderation system shipped in `v0.2.0`.

## Goals

- Kick, warn, mute, ban, temporary ban and IP ban with **mandatory reasons**.
- Punishment history with explicit states, staff notes, and a full audit trail.
- Enforcement that survives renames, restarts and console workarounds.
- A panel that never hides a control the server would allow, and never exposes
  one the account lacks.

## Data model

`V2__moderation.sql` adds:

- `punishments` — one row per action: `type`, `target_uuid`, `target_name`,
  `reason`, `staff_account_id`, `created_at`, `expires_at`, `revoked_at`,
  `revoked_by`. States are derived, not stored: `ACTIVE` while not revoked and
  (no expiry or future expiry), `EXPIRED` once a temporary punishment passes,
  `REVOKED` once lifted.
- `staff_notes` — private per-player notes (`author_name`, `body`).
- `audit_log` — append-only: `actor_account_id`, `actor_name`, `action`,
  `target_uuid`, `target_name`, `detail` (JSON), `created_at`.
- `player_ips` — last address observed per player (`player_uuid` PK, `ip`,
  `updated_at`, indexed on `ip`).

## Types and enforcement

| Type | Blocks join | Blocks chat | Notes |
| --- | --- | --- | --- |
| `BAN` | yes | — | permanent, UUID-keyed |
| `TEMP_BAN` | yes (until expiry) | — | expiry enforced from DB time |
| `IP_BAN` | yes (address match) | — | mirrors vanilla IP ban list when an address is known |
| `MUTE` | — | yes | expiry-aware; cancel + reminder message |
| `WARN` | — | — | history only |

Enforcement points (`ModerationListener`):

- `AsyncPlayerPreLoginEvent` (LOW): active join bans first, then IP-ban match
  against `player_ips` for the connecting address, then the vanilla
  `isBanned()` check so console bans still apply. The kick message includes the
  expiry and the reason.
- `PlayerJoinEvent` (MONITOR): records the connecting address for future IP
  bans.
- `AsyncChatEvent` (LOWEST): cancels chat for muted players and sends a reminder
  on the main thread.

Bans are written to Paper's **profile** ban list (`Bukkit.createProfile(uuid,
name)` + `BanList.Type.PROFILE`) so vanilla `/ban-list` sees them and renaming
an account cannot dodge a ban. Pardons/revoke remove both the plugin record and
the profile ban; IP bans also `pardon` the vanilla IP entry when lifted.

## Action pipeline

`ModerationService` is the single entry point for every action:

1. `requirePermission` — server-side check against the account's permissions.
2. `ModerationRules` — reason/note/duration validation (pure, unit tested).
3. Bukkit mutations run on the main thread (`onMainThread`, 10s timeout,
   `ApiException` propagated back to HTTP).
4. Audit entry via `AuditService.record(...)`.
5. `onRosterChange` publishes the `pm:players`-style roster event so open
   panels refresh.

Permission nodes: `playermanager.moderation.{view,kick,ban,ipban,pardon,mute,
warn,op,whitelist,notes}`. The owner account holds `*`; non-owner accounts get
explicit nodes (staff management UI arrives with Stage 6).

## API

See `docs/API.md` for the full surface. Highlights:

- Actions return `204` (kick, ipban, pardon, op, whitelist, unmute, revoke,
  note delete) or the punishment JSON (warn, mute, ban).
- `GET /api/moderation/active` powers the moderation overview; `GET /api/audit`
  is the paginated, filterable trail.
- `PUT /api/server/whitelist` toggles the whitelist and immediately publishes
  `server.status` over SSE so every open panel updates.

## Frontend

- `modal.js` — accessible dialog (`openDialog`) and the shared reason/duration
  form (`openModerationDialog`): required reason textarea, optional duration
  select (Permanent/1h/6h/1d/7d/30d), focus trap, Escape to close, submit on
  Enter.
- `views/moderation-ui.js` — shared punishment rows, note cards, permission
  helpers (`can`, `canRevokePunishment`) and audit action labels.
- Profile: action bar (kick/warn/mute/ban/IP ban/pardon), access actions
  (op/whitelist), punishments panel with revoke, staff notes with add/delete,
  last recorded IP. Actions the account lacks are not rendered; the server
  re-checks regardless.
- `/moderation`: whitelist switch, active punishments (revocable), and the
  paginated audit log.

## Testing

- Unit: `ModerationRules` validation, `PunishmentService` state transitions and
  mute/expiry logic, `StaffNoteService`, `AuditService`, `PlayerIpRepository`
  (H2-free, real SQLite in a temp file, seeded `accounts` row for FKs).
- Live (Paper 26.3): pre-login ban kicks with reason/expiry, IP-ban chain
  (recorded address blocks a fresh account), pardon re-enables join, whitelist
  toggle flips `server.status.whitelist`, audit entries recorded for every
  action, 400 on missing reason.
- Browser (Playwright): moderation page render, whitelist toggle sync, warn
  dialog validation, note add/delete, revoke state change.
- Known harness limit: the 26.1 protocol bot cannot send serverbound packets on
  this server (ViaVersion 5.13.2 rewrite crash), so chat-cancel enforcement is
  verified by unit tests + API state rather than a live bot chat. See
  `notes/PROJECT-NOTES.md`.

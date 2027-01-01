# Moderation

Everything the Moderation page and the profile's punishment panel can do, and
exactly how enforcement works on the server.

## Punishment types

| Type | What it does | Duration |
| --- | --- | --- |
| **Kick** | Disconnects the player with the reason. Not stored as a punishment. | — |
| **Warning** | Stored, shown on the profile and in active punishments until revoked. Online players also get the message in-game. | Permanent until revoked |
| **Mute** | Cancels chat **and** private-message commands (`/msg`, `/tell`, `/w`, `/t`, `/r`) for the player. Online players get a notice. | 1 minute – 1 year, or permanent |
| **Ban / Temporary ban** | Blocks joining. Written to Paper's profile ban list (UUID-keyed) so renames can't dodge it and vanilla tooling sees it too. Online players are kicked with the reason and expiry. | Permanent or timed |
| **IP ban** | Blocks the address the plugin recorded for that player on a previous join, matched at pre-login against the connecting address. Only addresses this server actually observed — no guessing, no subnets. | Permanent |

Every punishment except kick requires a **reason** (1–250 characters,
whitespace-collapsed). Temporary durations are clamped to 1 minute – 525,600
minutes (1 year).

## Enforcement points

- **Pre-login** (`AsyncPlayerPreLoginEvent`): active join bans block the
  connection with the reason and expiry; connecting addresses are matched
  against recorded addresses of IP-banned players; Paper's own profile ban
  list is honored as a fallback, so console-applied bans work too.
- **Chat** (`AsyncChatEvent`, MONITOR): muted players' chat is cancelled and
  they get "You are muted and cannot chat right now."
- **Commands** (`PlayerCommandPreprocessEvent`, LOW): the same muted message
  blocks `/msg`, `/tell`, `/w`, `/t`, `/r` — closing the classic mute bypass.

Mute state is cached in memory and rebuilt from the database at startup, so
expiry is enforced without polling.

## States, pardon and revoke

Punishment states are derived, not stored: **ACTIVE** (not revoked, no expiry
or future expiry), **EXPIRED** (a temporary punishment whose time passed),
**REVOKED** (lifted early). The history keeps every row — revoked and expired
included — so the profile tells the whole story.

- **Pardon** lifts all active bans (including IP bans) for a player in one go.
- **Revoke** lifts one specific punishment; the button's permission matches
  the punishment type (bans need `…moderation.pardon`, mutes need `…mute`,
  warnings need `…warn`).
- Revoking a ban also pardons the profile ban entry; revoking an IP ban
  pardons the recorded address.

## Notes

Private per-player notes (up to 2000 characters) visible to anyone with
`playermanager.moderation.notes` — the place for "watch this one" context that
doesn't belong in a punishment reason. Deletable, audited.

## Audit log

Append-only. Every moderation action, player action, note add/remove,
whitelist change and punishment revoke records actor, action name, target,
detail (reason, ids, sanitized payloads) and timestamp. Filterable by target
UUID/name and action, paginated. Nothing in the panel deletes audit rows.
The log can be exported as CSV or JSON (`GET /api/audit/export`, ≤10,000
rows) — same filters as the list view.

## Reason templates

Every punishment dialog ships quick-fill reason chips — Griefing,
Hacking / X-ray, Spamming, Toxicity / harassment, Scamming, Unofficial
client, Off-topic, Impersonation — so common reasons are one click instead
of hand-typed. Chips only fill the reason box; the reason text can be edited
freely before submitting.

## Whitelist

Two levels:

- **Server whitelist** (`PUT /api/server/whitelist` or the Moderation page
  switch) — `Bukkit.setWhitelist`, published to every open panel instantly.
- **Per-player** (`…/whitelist` endpoint or profile action) — adds/removes a
  player from the whitelist.

Both require `playermanager.moderation.whitelist`.

## Permissions

| Permission | Covers |
| --- | --- |
| `playermanager.moderation.view` | Moderation page, active punishments, audit log, reports inbox, live chat, punishment/notes/IP reads |
| `playermanager.moderation.kick` | Kicking |
| `playermanager.moderation.warn` | Warnings (and revoking warnings) |
| `playermanager.moderation.mute` | Muting, unmuting, revoking mutes |
| `playermanager.moderation.ban` | Permanent and temporary bans |
| `playermanager.moderation.ipban` | IP bans |
| `playermanager.moderation.pardon` | Pardons and revoking bans |
| `playermanager.moderation.op` | Granting/removing operator |
| `playermanager.moderation.whitelist` | Whitelist membership and the server switch |
| `playermanager.moderation.notes` | Staff notes |

The owner role (`*`) has all of them. Checks happen server-side on every
request — the UI hiding a button is cosmetic, never the boundary.

## Operator & console interaction

Bans applied with vanilla `/ban` still apply (the pre-login check reads
Paper's ban list). Panel actions write to the same lists, so there is one
source of truth. Operator status changes go through `OfflinePlayer.setOp`,
audited as `moderation.op` / `moderation.deop`.

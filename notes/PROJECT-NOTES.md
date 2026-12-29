# Project notes (working knowledge)

Operational notes for building and testing PlayerManager-Free. Keep this file
updated as stages land. Nothing here is shipped inside the plugin jar.

## Repository and identity

- Repo root: `/media/Data/Europa/PlayerManager-Free`
- All commits authored as **aloramiaa** (`git -C . config user.name aloramiaa`).
- Remote: `https://github.com/aloramiaa/PlayerManager-Free.git` (push is a
  manual step; do not push from automation without explicit approval).
- Stage tags: `v0.1.0` basics, `v0.2.0` moderation, `v0.3.0` actions,
  `v0.4.0` inventory, `v0.5.0` stats, `v1.0.0` extras.
- `gradle.properties` holds the single version source. The panel topbar and
  the skin User-Agent both read it (SkinService takes the version from
  `getPluginMeta().getVersion()`).

## Test server

- Lives in `.server/` (gitignored). Paper 26.3 build 278, offline mode,
  port **25575**, panel on **127.0.0.1:18080**.
- Owner account: `aloramia` / `correct-horse-battery`.
- Helpers:
  - `scripts/test-server.sh prepare` (repo root) — downloads Paper, copies the
    built jar, writes eula/config.
  - Start helper (recreated as needed): `/tmp/opencode/start-server.sh` keeps a
    FIFO writer open and waits for `Done (`. Stop with `printf 'stop\n' >
    .server/console.in`, then wait for the JVM to exit before `prepare`.
    Console input: `printf 'cmd\n' > .server/console.in`.
- API smoke testing: log in with curl, save the cookie jar and CSRF token:

  ```bash
  curl -s -c /tmp/opencode/pm-cookies.txt -H 'Content-Type: application/json' \
    -d '{"username":"aloramia","password":"correct-horse-battery"}' \
    http://127.0.0.1:18080/api/login   # response contains csrfToken
  # then: -b /tmp/opencode/pm-cookies.txt -H "X-CSRF-Token: $TOKEN"
  ```

  Note: the shell here is **zsh** — unquoted `$VAR` is not word-split, so pass
  curl headers explicitly instead of packing them into a variable.

- Known players are seeded through `usercache.json` plus `banned-players.json`
  and `whitelist.json` in `.server/`. The plugin DB (`plugins/PlayerManager-Free/data.db`,
  sqlite3 CLI available) only tracks players who actually joined: `players`,
  `player_ips`, `player_sessions`, `punishments`, `staff_notes`, `audit_log`,
  `accounts`, `web_sessions`, `meta`.
- To reset the directory to the canonical Alice/Bob/Charlie state: stop the
  server, delete extra rows from `players`/`player_ips`/`player_sessions`,
  prune `usercache.json`, and delete matching files under
  `world/players/{data,advancements,stats}/` (Paper 26.3 layout — there is no
  `world/playerdata/` directory).

## Bot harness (minecraft-protocol)

- Install `minecraft-protocol@1.68.0` in `/tmp/opencode/bot` (default version
  26.1 connects to Paper 26.3 through Via). `/tmp/opencode/bot/join.js` is a
  join-only observer: `node join.js <Name> <stayMs>` logs login, position,
  system chat, kicked and error events. It sends no interactive play packets
  and can stay online long enough to verify online actions, messages,
  teleports, kill/wipe and queued replay on join. Kill it with SIGTERM to test
  the offline transition.
- **Limitation (verified):** a 26.1 client that sends serverbound play packets
  (chat/commands/teleport accept in the earlier bot) crashes ViaVersion
  5.13.2 serverbound rewriting (`ACCEPT_TELEPORTATION` DecoderException) ~1s
  after join. This is a ViaVersion/ViaBackwards harness issue, not a plugin
  issue. Consequences:
  - Chat/mute enforcement and normal player input cannot be verified through
    the bot; mute logic is covered by unit tests (`PunishmentService.isMuted`)
    plus API-state checks.
  - Join bans, IP bans and kicks are fully verifiable (they happen before any
    serverbound packet is needed), and join-only bots verify server-to-client
    messages/teleports and pending replay.
- `packet_chat_message` (26.1 serverbound) fields: message, timestamp i64,
  salt i64, signature optional buffer<256>, offset varint, acknowledged
  buffer<3>, checksum u8. The format was correct; the crash is in Via.

## Verified Stage 2 behaviour (live, 2026-12-28)

- warn/note/punishments/active/audit endpoints all work; audit entries carry
  actor, target, detail (reason, punishmentId/noteId).
- Whitelist toggle: `PUT /api/server/whitelist` → 204, status record now has a
  `whitelist` boolean, and the route publishes `server.status` over SSE.
- Temp ban kicked a reconnecting bot pre-login with the exact reason + expiry
  message. Pardon revoked BAN/TEMP_BAN/IP_BAN and the player rejoined.
- IP ban chain: join records the address in `player_ips`; a fresh account from
  the same address was blocked with the IP ban reason. IP bans only match
  addresses this plugin recorded (they also mirror into the vanilla IP ban
  list when an address is known).
- `ipban` returns **204** (not a punishment body) — the frontend does not read
  the body, so this is fine, but do not "fix" it blindly.
- Reason validation returns 400 `A reason is required.`
- Punishment states observed: ACTIVE → REVOKED after revoke/pardon; history
  keeps every record.

## Verified Stage 3 behaviour (live, 2026-12-29)

- API smoke: offline queue returns 202 with pendingId; kill offline returns 409
  `player_not_online`; invalid item/wipe confirmation return 400; cancel pending
  returns 204 and cancels the corresponding placeholder backup.
- Live join-only bot join replayed queued actions in order (message, gamemode,
  teleport, give, effects, vitals, feed, clear effects, clear inventory, wipe):
  message arrived in chat, live context showed expected health/hunger/XP/mode/
  position/effects, and pending rows moved to `APPLIED`.
- Online actions applied immediately (200): message delivered, teleport moved
  the player and logged a position packet, gamemode/heal/feed/vitals updated
  live context, give added items (verified via console `data get entity Alice
  Inventory`), clear inventory emptied it, effects add/clear changed the live
  effects list, kill set health to 0, wipe revived/teleported and reset state.
- Wipe backup verified: gzipped JSON in `backups/` captured inventory slots,
  effects, location and vitals (XP level 7 → xpTotal 91); `backups` row status
  ready. Offline queued wipe created placeholder (`queued`), then wrote the
  snapshot on join before wiping.
- Permissions hidden/enforced server-side; owner sees 12 tiles; kill disabled
  offline in UI; offline banner and pending queue with cancel verified.
- Browser e2e (Playwright-core + cached chromium-1260):
  `/tmp/opencode/e2e/offline.mjs` (46 checks) and `online.mjs` (45 checks),
  both green with zero console/page errors and no mobile horizontal overflow.

## Paper 26.3 API gotchas (verified)

- `Player.setExperienceLevelAndProgress(int)` takes **total experience
  points**, not a level — passing 9 produced level 1. For "set XP level" use
  `setLevel(level)`, `setExp(0f)` and `setTotalExperience(totalForLevel)`
  (classic formula capped to int).
- `Player.setHealth(0)` kills immediately; the player stays online on the
  death screen. `player.teleport(...)` on a dead player silently does not move
  them, so wipe calls `player.spigot().respawn()` when `player.isDead()` before
  resetting and teleporting (otherwise the overworld spawn teleport is lost).
- `ItemStack.serializeAsBytes()` / `deserializeBytes()` exist and round-trip
  into Base64 for backup snapshots.
- `Player.setStatistic(statistic, 0)` works for UNTYPED stats; ITEM/BLOCK/ENTITY
  stats need `setStatistic(statistic, Material/EntityType, 0)` and can throw
  IllegalArgumentException for invalid combinations, so reset loops catch and
  continue per entry.
- `Registry.EFFECT` iteration and `Material.matchMaterial` need a live server
  registry; pure unit tests for `ActionRules` must inject resolver functions
  rather than touching Bukkit registries directly (test worker has no
  RegistryAccess).
- `Bukkit.getWorlds()` order is not guaranteed; wipe picks the first NORMAL
  environment world for overworld spawn instead of `getWorlds().get(0)`.
- `PlayerJoinEvent` pending replay one tick later worked in live tests; a
  join-only bot received teleport position packets after spawn.

- `Bukkit.banIP(String)` takes the address only; for reason + source use the
  raw-typed `Bukkit.getBanList(BanList.Type.IP)` (raw type resolves the
  `BanList<String>` overload ambiguity) and cast `(Date) null` to disambiguate
  the Date/Instant/Duration overloads.
- `AsyncPlayerPreLoginEvent.getAddress()` → `InetAddress`;
  `Player.getAddress()` → `InetSocketAddress` (use `.getAddress().getHostAddress()`).
- `AsyncPlayerPreLoginEvent.Result`: ALLOWED / KICK_FULL / KICK_BANNED /
  KICK_WHITELIST / KICK_OTHER; `disallow(Result, Component)` exists.
- No `runEntity` in BukkitScheduler — use `runTask(plugin, ...)`.
- `AsyncChatEvent` is `io.papermc.paper.event.player.AsyncChatEvent`.
- Profile bans: `Bukkit.createProfile(uuid, name)` + `BanList.Type.PROFILE`
  so renames cannot dodge bans; `isBanned()` is also enforced pre-login.
- DB FKs are enforced: unit tests must seed an `accounts` row before inserting
  punishments/notes that reference `staff_account_id`.
- `ModerationService.onMainThread` runs Bukkit mutations on the main thread via
  CompletableFuture with a 10s timeout and propagates ApiException.

## Frontend conventions

- Plain ES modules, no build step. `dom.js` (escapeHtml/toast/setButtonBusy),
  `format.js` (formatDateTime/relativeTime/...), `icons.js` (inline SVG icon()),
  `api.js` (fetch wrapper with CSRF + 401 handling), `modal.js` (openDialog /
  openModerationDialog).
- Views mount via `mountX(root, ctx)` and return a dispose function. `ctx`
  provides `state`, `setTitle`, `refreshStatus`, `params`, `playersUrl`.
- Events: `pm:players` (roster change) and `pm:status` (server status change)
  are dispatched on `window`; views subscribe and clean up in dispose.
- Buttons use `data-action` attributes handled by one delegated click listener.
- Permission gating: `can(account, perm)` from `views/moderation-ui.js`; the
  owner account has `*`. UI hiding is cosmetic — the server re-checks everything.

## Testing

- Unit tests: `./gradlew test` (JUnit 5, no server needed).
- Build: `./gradlew clean test build` → `build/libs/PlayerManager-Free-<ver>.jar`.
- Stage 3 browser suites: `/tmp/opencode/e2e/offline.mjs` (queue actions,
  pickers, dialogs, cancel, wipe confirmation, mobile overflow) and
  `/tmp/opencode/e2e/online.mjs` (spawns the join-only bot, verifies queued
  replay, live actions, offline transition, SSE refresh). Run offline first on
  a clean pending queue, then online. Use a short wait (~80ms) after opening a
  dialog before Playwright `fill()` — `openDialog` focuses inputs on the next
  animation frame, which can race very fast fills.
- Older Stage 1/2 e2e asserted exact player counts (3 players:
  Alice/Bob/Charlie); reset the test server state (see above) before a clean
  full-suite run.

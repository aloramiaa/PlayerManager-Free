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
  - `/tmp/opencode/restart-server.sh` — stop via console FIFO, prepare, start,
    wait for `Done (`. Console input: `printf 'cmd\n' > .server/console.in`.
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

- `/tmp/opencode/pmtest/bot.js` — join/spawn/kick observer for version 26.1.
  Usage: `node bot.js <Name> <stayMs> [chatMessage]`.
- **Limitation (verified):** a 26.1 bot can join, receive packets and log in,
  but **any serverbound play packet** (chat, command) crashes ViaVersion
  5.13.2 serverbound rewriting (`ACCEPT_TELEPORTATION` DecoderException) and
  the server disconnects the bot ~1s after join. This is a ViaVersion/ViaBackwards
  harness issue, not a plugin issue. Consequences:
  - Chat/mute enforcement cannot be verified through the bot. Mute logic is
    covered by unit tests (`PunishmentService.isMuted`) plus API-state checks.
  - Join bans, IP bans and kicks are fully verifiable (they happen before any
    serverbound packet is needed).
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

## Paper 26.3 API gotchas (verified)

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
- Browser suite: `/tmp/opencode/pmtest/e2e.js` (Playwright, chromium). Run with
  the test server up: `node e2e.js`. Writes screenshots to `/tmp/opencode/shots`
  and a `summary.json`; exits non-zero on any console/page error or failed check.
- The e2e asserts exact player counts (3 players: Alice/Bob/Charlie) — reset the
  test server state (see above) before a clean run.

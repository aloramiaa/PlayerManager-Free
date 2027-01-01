# Live chat & console

Real-time visibility into what the server is saying and doing — for staff who
should have it.

## Chat capture

- Player chat is captured from Paper's `AsyncChatEvent` (MONITOR, uncancelled
  messages only) — the panel sees exactly what players saw.
- Each message is persisted to SQLite (`chat_log`) and streamed to every open
  panel over Server-Sent Events (`chat.message`).
- Messages are capped at **320 characters** on capture (vanilla clients cap at
  256; modified clients can send more — the panel trims instead of storing
  whatever arrives).
- History **survives restarts**: the live page loads the newest messages from
  the database, then follows the stream. The in-memory buffer is gone — the
  database is the single source of truth.
- Retention: the newest `chat.log-limit` messages (default 200, clamped
  50–1000) are kept; older rows are trimmed at startup.

**Privacy:** anyone with `playermanager.moderation.view` can read chat. There
is no per-message filtering. If that doesn't fit your server, don't grant the
permission.

## The stream

`GET /api/events` is a `text/event-stream` endpoint. Events:

| Event | Payload | When |
| --- | --- | --- |
| `connected` | `{ ok: true }` | stream established |
| `server.status` | full status object | every capture (1/s) and whitelist changes |
| `players.changed` | `{ uuid }` | roster change |
| `chat.message` | id, uuid, name, message, createdAt | a player chats |
| `report.created` | report object | a report is filed |
| `report.resolved` | report object | a report is resolved |

Up to 64 concurrent streams; each subscriber has a bounded queue (64) that
drops the oldest frame under pressure, so one slow tab can't stall the others.
Keepalives every 15 seconds. If the stream can't be established or drops, the
frontend falls back to polling and the topbar pill shows `Polling`.

## Console sender

The right-hand panel on the Live page:

- **Gated twice** — requires `playermanager.console` **and**
  `console.enabled: true` in config. When disabled, the UI hides the console
  and the server rejects commands with `403 console_disabled`.
- Commands run via `Bukkit.dispatchCommand(console, …)` **on the Paper main
  thread** with a 10-second timeout — a hanging command fails the request
  (`503`), it never wedges the server.
- Leading slashes are stripped; commands are 1–500 characters.
- Every send echoes the command and its outcome in the panel.
- The console is the real server console: everything sent here runs with full
  permissions. Grant `playermanager.console` accordingly.

## Relationship to moderation

Muted players are blocked from chat here *and* from PM commands — see
[Moderation](MODERATION.md#enforcement-points). The live chat page shows what
muted players *couldn't* say only in the sense that it shows nothing: cancelled
messages are never captured or streamed.

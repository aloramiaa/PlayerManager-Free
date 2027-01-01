# Reports & Discord alerts

Let players flag problems in-game, and let your Discord know when something
needs eyes.

## The `/report` command

```text
/report <player> <reason>
```

- Players need `playermanager.report` (operators have it by default). The
  target argument is a real online player — Brigadier suggests names.
- Reason: 1–500 characters.
- **Cooldown:** one report per reporter per 60 seconds; spamming gets
  "You must wait N seconds before reporting again."
- On success the reporter gets "Report filed against X. Thank you."
- Console and command blocks can't file reports (players only).

Reports land in the panel's inbox instantly — no restart, no refresh needed.

## The reports inbox

Moderation → Reports (requires `playermanager.moderation.view`):

- **Open / Resolved / All** filters with pagination (25 per page).
- Each row: reporter → target, reason, relative time (absolute on hover).
- **Resolve** flips the report to resolved with your username and timestamp;
  open rows are visually marked.
- New and resolved reports stream into the inbox over SSE (`report.created`,
  `report.resolved`) while you watch it.

Resolving doesn't punish anyone — it's triage. Act on a report through the
normal moderation tools if it deserves it.

## Discord webhook alerts

Optional. When `discord.enabled: true` and `discord.webhook-url` is set:

- **New report filed** — reporter, target, reason.
- **New ban** — type (permanent / temporary / IP), target, reason, staff, and
  a Discord-formatted expiry timestamp when temporary.

Setup: **Server Settings → Integrations → Webhooks → New Webhook** → pick the
channel → copy URL → paste into `config.yml` → restart.

The webhook is fire-and-forget: payloads are sent asynchronously with a 5-second
connect timeout, failures are logged as warnings, and **reports and bans are
never blocked by Discord** being down, slow or rate-limited. Payloads are
serialized with proper JSON escaping (backslashes, quotes and control
characters in player-controlled reasons can't corrupt an alert).

The webhook URL is admin-configured and used as-is; only enable it on servers
where you control the config file.

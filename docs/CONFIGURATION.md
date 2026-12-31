# Configuration

All settings live in `plugins/PlayerManager-Free/config.yml`. The file is
written on first start with sane defaults; edit it and restart the server —
the plugin reads config at startup only.

```yaml
web:
  bind: "127.0.0.1"
  port: 8080
  session-hours: 12
  secure-cookies: false
  public-url: ""

skins:
  enabled: true
  cache-hours: 24

playtime-checkpoint-seconds: 60

discord:
  enabled: false
  webhook-url: ""

chat:
  log-limit: 200

console:
  enabled: true

backups:
  retention-days: 30
```

## `web`

| Key | Default | Notes |
| --- | --- | --- |
| `bind` | `127.0.0.1` | Interface the panel listens on. Keep it loopback and use a [reverse proxy](INSTALLATION.md#remote-access-reverse-proxy--https) for remote access. `0.0.0.0` works if you know why you want it. |
| `port` | `8080` | TCP port. `0` picks a free port; the real URL is printed at startup. Must be 0–65535. |
| `session-hours` | `12` | How long a panel login stays valid (minimum 1). Sessions are sliding: activity keeps them alive up to the limit. |
| `secure-cookies` | `false` | Add `Secure` to the session cookie. Set `true` when the panel is served over HTTPS. |
| `public-url` | `""` | Optional external address shown in the console banner and `/playermanager`. Leave empty to derive it from `bind` + `port`. |

## `skins`

| Key | Default | Notes |
| --- | --- | --- |
| `enabled` | `true` | Fetch and cache player skins for heads and the 3D model. Skins are only looked up from Mojang on online-mode servers; offline-mode servers get generated placeholder heads/skins deterministically derived from the UUID. |
| `cache-hours` | `24` | How long a cached skin is reused before it's refreshed. Minimum 1. |

Fetches are locked to `https://*.minecraft.net`, capped at 512 KB, validated
as 64×N skin images, and failures back off for 5 minutes per player.

## `playtime-checkpoint-seconds`

Default `60`, clamped to 10–3600. How often online playtime is checkpointed
and statistics/inventory snapshots are refreshed while players are online.
Lower values mean fresher panel data and slightly more SQLite writes.

## `discord`

| Key | Default | Notes |
| --- | --- | --- |
| `enabled` | `false` | Send webhook alerts for new reports and new bans. Requires a non-empty `webhook-url`. |
| `webhook-url` | `""` | Your Discord webhook URL. |

Setup: **Server Settings → Integrations → Webhooks → New Webhook**, pick the
channel, copy the URL, paste it here, set `enabled: true`, restart. Alerts are
fire-and-forget: if Discord is down or slow, the panel logs a warning and
carries on — reports and bans are never blocked by the webhook.

## `chat`

| Key | Default | Notes |
| --- | --- | --- |
| `log-limit` | `200` | How many chat messages are kept in history (clamped 50–1000). Older rows are trimmed from the database at startup, so a long-running server can't grow the table without bound. The live page always shows the newest messages regardless. |

Captured messages are capped at 320 characters each (vanilla clients cap at
256; modified clients can send more — the panel trims instead of storing
whatever arrives).

## `console`

| Key | Default | Notes |
| --- | --- | --- |
| `enabled` | `true` | Master switch for the panel console. When `false` the panel hides the console UI **and** the server rejects every console command with `403 console_disabled` — even for accounts that hold the `playermanager.console` permission. |

When enabled, sending still requires the `playermanager.console` permission,
commands run on the Paper main thread with a 10-second timeout, and every
send is visible to whoever is at the console.

## `backups`

| Key | Default | Notes |
| --- | --- | --- |
| `retention-days` | `30` | Backups older than this are deleted — file and row — at startup. `0` keeps everything. Clamped to 0–365. |

Backups are the gzipped JSON snapshots written before every destructive
action (wipe, stats/advancements reset, and before restores). Rows stay
useful even to a restore tool — `hasFile: false` means the file vanished
(moved, deleted, or never written) while the row survived.

## `updates`

| Key | Default | Notes |
| --- | --- | --- |
| `enabled` | `true` | Check the latest release for a newer version on startup (and via `/playermanager update`). |
| `auto-install` | `true` | Download and install the new jar automatically (restart required). When `false`, the plugin only notifies you. |
| `api-url` | GitHub latest-release endpoint | The release endpoint to check. HTTPS required — plain HTTP is accepted only for loopback hosts, for local mirrors. |

The updater verifies every download (valid zip + `paper-plugin.yml` declaring
the expected version) before touching anything, keeps the old jar as `.bak`,
and can never leave the server without a loadable plugin. Full details:
[UPDATES.md](UPDATES.md).

## `terminal`

| Key | Default | Notes |
| --- | --- | --- |
| `animation` | `true` | Play the startup banner line by line instead of all at once. |

Colors are truecolor ANSI and only emitted when a real console is attached —
under `nohup`/systemd the output stays plain text for clean log files.
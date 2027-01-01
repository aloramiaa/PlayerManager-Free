# Configuration

All settings live in `plugins/PlayerManager-Free/config.yml`. The file is
written on first start with sane defaults; edit it and restart the server —
the plugin reads config at startup only.

Since v2.2 you can also edit most of it from the panel itself: the owner-only
**Settings** page validates every value, writes it back to `config.yml` in
place (comments preserved) and tells you what needs a restart. Keys added by
newer versions are merged into existing config files automatically at startup.

```yaml
web:
  bind: "127.0.0.1"
  port: 8080
  session-hours: 12
  secure-cookies: false
  public-url: ""

assets:
  accept-download: false

skins:
  enabled: true
  cache-hours: 24
  history:
    enabled: true
    retention-days: 90

skinsrestorer:
  enabled: auto

economy:
  enabled: auto
  max-amount: 1000000000

luckperms:
  enabled: auto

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
| `bind` | `127.0.0.1` | Interface the panel listens on — the address only, never `"address:port"`. Set the port in `port`. For IPv6 use a bare literal like `"::1"`. Keep it loopback and use a [reverse proxy](INSTALLATION.md#remote-access-reverse-proxy--https) for remote access. `0.0.0.0` works if you know why you want it, but the panel speaks plain HTTP. |
| `port` | `8080` | TCP port. `0` picks a free port; the real URL is printed at startup. Must be 0–65535. |
| `session-hours` | `12` | How long a panel login stays valid (minimum 1). Sessions are sliding: activity keeps them alive up to the limit. |
| `secure-cookies` | `false` | Add `Secure` to the session cookie. Set `true` when the panel is served over HTTPS. |
| `public-url` | `""` | Optional external address shown in the console banner and `/playermanager`. Leave empty to derive it from `bind` + `port`. |

## `assets`

| Key | Default | Notes |
| --- | --- | --- |
| `accept-download` | `false` | EULA gate for item icons. The plugin does not bundle Minecraft icon textures; it extracts them at runtime from the official client jar for your server version (the same approach BlueMap uses). Set this to `true` only if you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA). |

**While `accept-download` is `false` the plugin runs in first-run setup
mode** (since v2.2; before that it disabled itself entirely). The web panel
starts but restricted — only the wizard, sign-in and settings endpoints
answer — and no player tracking, commands, listeners or jobs run. Accept the
EULA in the wizard (recommended: live download progress, no restart needed),
or add the two lines below and restart:

```yaml
assets:
  accept-download: true
```

Existing configs created by v1.3.0 or earlier have no `assets:` section and
default to `false` after an upgrade. Turning the flag back off puts the
plugin in setup mode again until it is re-accepted — a signed-in owner can
finish the wizard from the panel without a setup code.

When enabled, the first startup (and the first startup after a Minecraft
version change) downloads the client jar from Mojang over HTTPS
(`piston-meta.mojang.com` / `piston-data.mojang.com`), verifies its size and
SHA-1, extracts flat 16×16 item icons into `plugins/PlayerManager-Free/assets/icons/`,
and publishes them with an index. The web server starts immediately while
extraction runs in the background; missing icons show a placeholder until it
finishes. No textures are redistributed in the plugin jar.

Offline server? Drop the official client jar for your server version at
`plugins/PlayerManager-Free/assets/clients/client-<version>.jar` (for example
`client-1.21.4.jar`) before starting. `accept-download: true` is still required.
Extraction failures are logged with the hosts to allow and a retry hint; the
panel keeps running with placeholder icons. If a download fails, delete the
partial `.jar.tmp-*` file or just restart and retry.

## `skins`

| Key | Default | Notes |
| --- | --- | --- |
| `enabled` | `true` | Fetch and cache player skins for heads and the 3D model. With [SkinsRestorer](#skinsrestorer) installed the skin players actually wear on the server wins; otherwise Mojang profiles are used on online-mode servers, and offline-mode servers get generated placeholder heads/skins deterministically derived from the UUID. |
| `cache-hours` | `24` | How long a cached skin is reused before it's refreshed. Minimum 1. |
| `history.enabled` | `true` | Record skin changes over time and show them as a timeline on the profile. |
| `history.retention-days` | `90` | Delete skin history older than this at startup. `0` keeps everything. Clamped to 0–3650. |

Mojang fetches are locked to `https://*.minecraft.net`, capped at 512 KB,
validated as 64×N skin images, and failures back off for 5 minutes per
player. SkinsRestorer-sourced URLs come from the admin-installed plugin (not
player-controllable profile data) and keep the same size and PNG validation.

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
## `coreprotect`

Optional [CoreProtect integration](LOGS.md) — the **Logs** tab reads CoreProtect's
database (v24+), so nothing is duplicated and no extra data is stored by the panel.

```yaml
coreprotect:
  # auto  = enable the Logs tab when CoreProtect is installed (default)
  # true  = behave as if required (startup warning when missing)
  # false = disabled entirely, the Logs tab is hidden
  enabled: auto

  # Default lookback window for queries (hours).
  default-hours: 24
  # Maximum lookback window allowed for a query (hours). 168 = 7 days.
  max-hours: 168
  # Rows returned per page.
  page-size: 50

  # Roles allowed to view commands, chat and session logs. Blocks and items
  # are visible to everyone with the logs permission; commands/chat/sessions
  # can expose private conversations, so they default to owner and admin.
  sensitive-roles:
    - owner
    - admin
```

| Key | Default | Notes |
| --- | --- | --- |
| `coreprotect.enabled` | `auto` | `auto` / `true` / `false` |
| `coreprotect.default-hours` | `24` | Clamped to `[1, max-hours]` |
| `coreprotect.max-hours` | `168` | Clamped to `[1, 720]` |
| `coreprotect.page-size` | `50` | Clamped to `[10, 200]` |
| `coreprotect.sensitive-roles` | `owner, admin` | Names of roles allowed to see commands/chat/sessions |

The Logs endpoints also enforce the `playermanager.logs.view` and
`playermanager.logs.sensitive` permissions independently of this list — the UI
and the config only relax the *sensitive* gate, never the base one.

## `economy`

Optional [Vault](https://www.spigotmc.org/resources/vault.34315/) integration
— balance display and give/take buttons on player profiles. Requires Vault
**plus** an economy provider (EssentialsX, CMI, …); Vault alone registers no
economy service.

| Key | Default | Notes |
| --- | --- | --- |
| `economy.enabled` | `auto` | `auto` / `true` / `false` — same meaning as the other integration toggles. |
| `economy.max-amount` | `1000000000` | Hard cap per panel transaction. |

Vault has no set-balance operation, so the panel offers **give and take**
only. Every successful transaction is audit-logged with both balances;
failed/invalid attempts are not. Balances work for offline players through
the provider (EssentialsX supports this); a provider that rejects one surfaces
a clear error instead of queueing. Permissions: `playermanager.economy.view`
and `playermanager.actions.economy`.

## `luckperms`

Optional [LuckPerms](https://modrinth.com/plugin/luckperms) integration — a
read-only **Ranks & groups** card on player profiles (primary group flagged,
inherited groups included). Nothing here ever changes permissions.

| Key | Default | Notes |
| --- | --- | --- |
| `luckperms.enabled` | `auto` | `auto` / `true` / `false`. |

Permission: `playermanager.luckperms.view`.

## `skinsrestorer`

Optional [SkinsRestorer](https://modrinth.com/plugin/skinsrestorer)
integration — heads and the 3D model render the skin players **actually wear
on the server**, which is what you want on offline-mode servers (AuthMe &
friends) where Mojang profiles may not match what players see.

| Key | Default | Notes |
| --- | --- | --- |
| `skinsrestorer.enabled` | `auto` | `auto` / `true` / `false`. |

The integration is resolved reflectively (the published SkinsRestorer API jar
targets a newer Java than this plugin compiles against), so any API mismatch
degrades silently to Mojang profiles — it can never crash the panel. Skin
history (`skins.history.*`) records the source (`skinsrestorer` / `mojang`)
with every entry.

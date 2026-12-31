# Player Logs (CoreProtect integration)

PlayerManager-Free can read the database of [CoreProtect](https://modrinth.com/plugin/coreprotect)
and show it inside the panel as **Logs** (sidebar → Operations). This page is
**optional**: it activates automatically when CoreProtect (v24+) is installed,
and nothing is duplicated — every row you see is CoreProtect's own data.

> **Install CoreProtect** → restart your server → the Logs tab appears.
> Without CoreProtect the tab shows a friendly empty state instead of an error.

## What you can see

| Type | Contents | Sensitive? |
| --- | --- | --- |
| **Blocks** | Block breaks and placements with world + x/y/z, rolled-back marker | no |
| **Containers** | Chest/barrel transactions: `+container` (put in), `−container` (took out), amounts and item | no |
| **Items** | Item drops, pickups, throws, shooting, ender-chest moves | no |
| **Inventory** | Player inventory changes (death, pickup, container pulls) with source (`container`/`item`/`block`) | no |
| **Commands** | Every command a player ran, prefix-filterable | **yes** |
| **Chat** | Everything said in chat | **yes** |
| **Sessions** | Logins and logouts | **yes** |

All views are time-bounded (default 24 h, configurable up to 7 days) and paged (50 rows per page). The export button downloads a CSV of the current view (up to 5000 rows):
`time,player,action,world,x,y,z,rolled_back,detail`.

> **Blocks worldwide:** the stable CoreProtect API only offers block lookups anchored to a block or a radius, so the panel uses the classic lookup for the Blocks tab. Everything else uses the typed per-filter API.

## The page

- **Type tabs** — switch between the log categories you have permission for.
- **Player filter** — exact player name (case-insensitive on Paper, matched
  against CoreProtect's stored usernames). The profile page's **Logs** button
  deep-links here with the filter pre-filled.
- **Window** — last hour / 6 hours / 24 hours / 3 days / 7 days (server
  operators can raise the 7-day cap in config).
- **Refresh** — re-queries without losing your place.
- **Export CSV** — downloads the currently visible slice as a spreadsheet-friendly file.

## Permissions

Two permission keys control the tab (staff → roles → permission pickers):

| Permission | Grants |
| --- | --- |
| `playermanager.logs.view` | Blocks, containers, items, inventory, kills |
| `playermanager.logs.sensitive` | Commands, chat, sessions |

The owner wildcard (`*`) always sees everything. On top of the permission, the
`coreprotect.sensitive-roles` config list can open the sensitive tabs to whole
roles by name (default `owner`, `admin`). Sensitive access is enforced on the
server — the buttons are hidden **and** the endpoints return 403, never just hidden.

## Configuration

```yaml
coreprotect:
  # auto  = enable when CoreProtect is installed (default)
  # true  = behave as if required (startup warning when missing)
  # false = disabled entirely, the Logs tab is hidden
  enabled: auto

  # Default lookback window (hours) and the operator-raised ceiling.
  default-hours: 24
  max-hours: 168        # 7 days
  page-size: 50

  # Roles allowed to see commands/chat/session logs.
  sensitive-roles:
    - owner
    - admin
```

Changes apply on the next start. See [Configuration](CONFIGURATION.md#coreprotect).

## Performance & privacy

- Queries hit CoreProtect's own database; no copies are kept by this plugin.
- On busy servers use MySQL or DuckDB as CoreProtect's backend (SQLite is fine
  for small servers), and keep `page-size` at 50.
- Chat and command logs can contain private information — keep
  `sensitive-roles` tight, tell your players in your rules or MOTD, and remember
  your server's data policy like any other admin tool.

## What Player Logs is not

- **Not a rollback tool.** `/co rollback` stays a deliberate command — the panel
  never restores anything. Use `u:`/`t:`/`r:` filters in-game for rollbacks.
- **Not a replacement for backups.** CoreProtect cannot undo everything.
- **Not live.** The page is a snapshot; press Refresh to see new data.

## API

`GET /api/logs/status` → availability + visible types + page config.
`GET /api/logs?type=blocks&player=Notch&hours=24&page=1` → one page of entries.
`GET /api/logs/export.csv?...(global)` → CSV attachment.
See [API reference](API.md#logs) for the full schema and error codes.

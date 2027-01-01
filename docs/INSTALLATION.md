# Installation

## Requirements

| | |
| --- | --- |
| Server software | **Paper**, any release from **1.20 up to 26.4.1** |
| Java | **17+** — 17 for 1.20/1.20.4, 21 for 1.20.6 and 1.21.x, 25 for 26.x |
| A free TCP port | `8080` by default; change it in [config.yml](CONFIGURATION.md) |

PlayerManager-Free v2 is a single universal jar — one artifact for every
supported server. It is compiled against the Paper 1.20 API with Java 17
bytecode and hides every version-specific API difference behind a tested
compatibility layer. The full matrix below is boot-tested with the built-in
self-test on real servers:

| Paper line | Minecraft versions | Java |
| --- | --- | --- |
| 1.20.x | 1.20 / 1.20.1, 1.20.4 | 17 |
| 1.20.6 | 1.20.6 | 21 |
| 1.21.x | 1.21.1, 1.21.4, 1.21.11 | 21 |
| 26.x | 26.3, 26.4.1 | 25 |

SQLite, Gson, the 3D viewer, the web panel and its font are packaged inside
the jar. Minecraft item icons are **not** bundled: they are extracted at
runtime from the official client jar for your server version (like BlueMap),
so the first start needs outbound HTTPS access to Mojang's
`piston-meta.mojang.com` and `piston-data.mojang.com` (about 40 MB) — or you
can provide the client jar yourself. See [Item icons and the EULA](#item-icons-and-the-eula).

## Install

1. Download `PlayerManager-Free-<version>.jar` from the
   [releases page](https://github.com/aloramiaa/PlayerManager-Free/releases),
   or [build it yourself](BUILDING.md).
2. Copy it into your server's `plugins/` folder.
3. Start (or restart) Paper once. It writes `plugins/PlayerManager-Free/config.yml`
   and enters **first-run setup mode**: the console prints the panel URL and a
   one-time setup code. The panel is reachable, but player tracking, commands
   and jobs stay closed until setup completes.
4. Open the panel URL, enter the setup code, and follow the **first-run wizard**:
   1. Accept the [Minecraft EULA](https://aka.ms/MinecraftEULA) (required for
      the icon download; your acceptance is audit-logged).
   2. Download the official client jar (~40 MB) with **live progress** — if you
      pre-placed a client jar (see below) it is detected and the download is
      skipped.
   3. Optionally tune panel settings (everything is editable later from the
      panel's Settings page too).
   4. Create the owner account (3–32 character username, 10+ character password).

   The plugin finishes starting on the spot — **no second restart needed**.
5. You land on the dashboard. Once setup is complete the console prints the
   full banner:

   ```text
    ___ _                   __  __
   | _ \ |__ _ _  _ ___ _ _|  \/  |__ _ _ _  __ _ __ _ ___ _ _
   |  _/ / _` | || / -_) '_| |\/| / _` | ' \/ _` | '_/ -_) '_|
   |_| |_\__,_|\_, \___|_| |_|  |_\__,_|_||_\__,_\__, \___|_|
               |__/                              |___/

     PlayerManager-Free  v2.2.0  ·  by aloramia  ·  Paper 26.3
     Panel:  http://localhost:8080
   ```

Prefer editing a file instead of the wizard? Set `assets.accept-download:
true` in `config.yml` and restart — the wizard is a convenience, not the only
path. Icons extract in the background either way; missing icons show a
placeholder sprite until extraction finishes.

## Item icons and the EULA

PlayerManager-Free does not redistribute Minecraft textures. Like BlueMap,
it extracts flat item icons at runtime from the official Minecraft client
jar matching your server version:

- `assets.accept-download` is the **EULA gate**. While it is `false` (the
  default, including configs upgraded from v1.3.0 or earlier that lack the
  section) the plugin runs in **first-run setup mode**: the web panel starts
  but restricted — only the wizard, sign-in and settings endpoints answer —
  and no player tracking, commands, listeners or jobs run. The console prints
  exactly what to do.
- Accepting the EULA in the wizard (or setting the flag to `true`) confirms
  you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA). Wizard
  acceptance is audit-logged; turning the flag back off puts the plugin in
  setup mode again until it is re-accepted (the owner can sign in to the
  panel and finish the wizard without a setup code).
- The client jar is downloaded from Mojang over HTTPS, checked against the
  manifest's size and SHA-1, cached at
  `plugins/PlayerManager-Free/assets/clients/client-<version>.jar`, and
  extracted to `assets/icons/` (atomic publish on success). Re-extraction
  runs only when the Minecraft version changes or the index is missing.
- Offline servers can pre-place the client jar at
  `assets/clients/client-<version>.jar`; `accept-download: true` is still
  required.
- If the download or extraction fails, the panel still runs with placeholder
  icons and the console logs the failure with hosts to allowlist and retry
  instructions.

There are **no default credentials**. The setup code is generated with a
cryptographically secure random source, works exactly once, and stops working
the moment the owner account exists. If you miss it, run:

```text
/playermanager code
```

**from the server console** (not in-game) while setup is still open. Once the
owner exists, that command tells you setup is already complete.

## What gets created

```text
plugins/PlayerManager-Free/
├── config.yml      # all settings, written on first start
├── data.db         # SQLite database (WAL mode): accounts, players,
│                   # punishments, audit log, reports, chat, snapshots…
├── assets/
│   ├── clients/    # cached official client jar(s) used for icon extraction
│   └── icons/      # runtime-extracted item icons + index.json
├── skins/          # cached player skin textures
└── backups/        # gzipped player snapshots taken before destructive actions
```

Optional integrations never write into this folder beyond the above. For
[CoreProtect](https://modrinth.com/plugin/coreprotect) (v24+), install it as
its own plugin and the panel gains a **Logs** tab that reads CoreProtect's
database — see [Player Logs](LOGS.md).

Back up `data.db` (and the folder, ideally) like you back up the world — it
holds your panel accounts, punishments, notes and audit history. Player game
data itself is never stored here; the panel reads and writes through the
Paper API only.

## Updating

1. Stop the server (or use your panel's restart flow — the plugin unloads
   cleanly on `/reload`-style restarts too, but a real restart is safer).
2. Replace the jar with the new one. `config.yml` and `data.db` are kept —
   schema migrations run automatically on startup.
3. Start the server.

**Upgrading to v1.3.1 or later:** the existing `config.yml` has no `assets:`
section, so `assets.accept-download` defaults to `false` and the plugin will
disable itself on first start after the upgrade. The console prints clear
instructions. Add this to `config.yml` and restart:

```yaml
assets:
  accept-download: true
```

This applies to the self-updater too: if your server auto-installs v1.3.1+
and restarts, the plugin stays disabled with console guidance until you add
the setting. Set `updates.auto-install: false` beforehand if you want to
control when the upgrade lands.

**Upgrading to v2.0.0:** no new config keys and no server-version action —
v2 is a single universal jar for Paper 1.20 through 26.4.1, so the same jar
works on every supported server. The updater now also reads compatibility
metadata embedded in each release and refuses (keeping the current jar) if an
update does not support your server version. Migrations are forward-only, as
always.

Downgrading is not supported past minor versions: migrations are forward-only.

## Uninstalling

Stop the server, delete the jar, restart. That's it — the plugin registers no
persistent world changes. Delete `plugins/PlayerManager-Free/` too if you want
the panel data, cached client jar and extracted icons gone. Punishments the plugin applied through Paper's ban lists
stay in `banned-players.json` / the profile ban list until you lift them with
vanilla commands; the panel's own punishment rows disappear with the database.

## Remote access: reverse proxy & HTTPS

The panel listens on plain HTTP and defaults to `127.0.0.1`. That is on
purpose — it has no TLS of its own and should not be exposed raw to the
internet. To reach it remotely:

1. Keep `web.bind: "127.0.0.1"`.
2. Terminate TLS at nginx/Caddy/Traefik and forward to `http://127.0.0.1:8080`.
3. Set `web.secure-cookies: true` so the session cookie gets the `Secure` flag.
4. Live updates use Server-Sent Events — disable proxy buffering for the
   stream, or the panel silently falls back to polling:

```nginx
location / {
    proxy_pass http://127.0.0.1:8080;
    proxy_http_version 1.1;
    proxy_set_header Host $host;
    proxy_buffering off;
    proxy_read_timeout 1h;
}
```

The plugin does **not** trust `X-Forwarded-For`. Login rate limits apply to
the address the panel actually sees — usually your proxy. If that bothers
you, keep the panel local (Tailscale, SSH tunnel, etc.) — that's what it's
designed for.

## Port problems

If the console says the panel could not start, either another service owns the
port or `web.bind` could not be used. `web.bind` takes **only the address** —
`bind: "203.0.113.10:8080"` will not work. Put the address in `web.bind`
(`"127.0.0.1"`, `"0.0.0.0"`, a specific interface IP) and the port in `web.port`,
then restart. Setting `web.port: 0` picks a random free port; the actual URL is
printed in the console at startup. A `web.bind` value that cannot be parsed or
resolved stops the plugin at startup with an `Invalid configuration` error that
says exactly what is wrong.

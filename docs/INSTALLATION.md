# Installation

## Requirements

| | |
| --- | --- |
| Server software | **Paper 26.3** — built and tested against `26.3.build.278-stable` |
| Java | **25** |
| A free TCP port | `8080` by default; change it in [config.yml](CONFIGURATION.md) |

SQLite, Gson, the 3D viewer, the web panel and its font are packaged inside
the jar. Minecraft item icons are **not** bundled: they are extracted at
runtime from the official client jar for your server version (like BlueMap),
so the first start needs outbound HTTPS access to Mojang's
`piston-meta.mojang.com` and `piston-data.mojang.com` (about 50 MB) — or you
can provide the client jar yourself. See [Item icons and the EULA](#item-icons-and-the-eula).

## Install

1. Download `PlayerManager-Free-<version>.jar` from the
   [releases page](https://github.com/aloramiaa/PlayerManager-Free/releases),
   or [build it yourself](BUILDING.md).
2. Copy it into your server's `plugins/` folder.
3. Start (or restart) Paper once. It writes `plugins/PlayerManager-Free/config.yml`
   and, because `assets.accept-download` defaults to `false`, disables itself
   with console guidance. Edit `config.yml` and accept the
   [Minecraft EULA](https://aka.ms/MinecraftEULA):

   ```yaml
   assets:
     accept-download: true
   ```

4. Start Paper again. The console prints the banner:

   ```text
    ___ _                   __  __
   | _ \ |__ _ _  _ ___ _ _|  \/  |__ _ _ _  __ _ __ _ ___ _ _
   |  _/ / _` | || / -_) '_| |\/| / _` | ' \/ _` | '_/ -_) '_|
   |_| |_\__,_|\_, \___|_| |_|  |_\__,_|_||_\__,_\__, \___|_|
               |__/                              |___/

     PlayerManager-Free  v1.3.1  ·  by aloramia  ·  Paper 26.3
     Panel:  http://localhost:8080
     Setup code:  XXXXX-XXXXX
   ```

5. Open the panel URL, enter the setup code, and choose your owner username
   and password (3–32 characters for the username, 10+ for the password).

The first startup downloads and extracts the icons in the background; the
web panel is available immediately and missing icons show a placeholder
sprite until extraction finishes.

## Item icons and the EULA

PlayerManager-Free does not redistribute Minecraft textures. Like BlueMap,
it extracts flat item icons at runtime from the official Minecraft client
jar matching your server version:

- `assets.accept-download` is a **hard gate**. If it is `false` (the default,
  including configs upgraded from v1.3.0 or earlier that lack the section),
  the plugin does not enable, the web server does not start, and no commands,
  listeners, updaters or jobs run. The console explains exactly what to add.
- Setting it to `true` confirms you accept the
  [Minecraft EULA](https://aka.ms/MinecraftEULA).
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

If the console says the panel could not start, another service owns the port.
Change `web.port` in `config.yml` and restart. Setting `web.port: 0` picks a
random free port; the actual URL is printed in the console at startup.
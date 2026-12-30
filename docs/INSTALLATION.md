# Installation

## Requirements

| | |
| --- | --- |
| Server software | **Paper 26.3** — built and tested against `26.3.build.278-stable` |
| Java | **25** |
| A free TCP port | `8080` by default; change it in [config.yml](CONFIGURATION.md) |

Anything else (SQLite, Gson, the 3D viewer, the item icons, the font) is
packaged inside the jar. There is nothing else to install.

## Install

1. Download `PlayerManager-Free-<version>.jar` from the
   [releases page](https://github.com/aloramiaa/PlayerManager-Free/releases),
   or [build it yourself](BUILDING.md).
2. Copy it into your server's `plugins/` folder.
3. Start (or restart) Paper. On first start the console prints the banner:

   ```text
    ___ _                   __  __
   | _ \ |__ _ _  _ ___ _ _|  \/  |__ _ _ _  __ _ __ _ ___ _ _
   |  _/ / _` | || / -_) '_| |\/| / _` | ' \/ _` | '_/ -_) '_|
   |_| |_\__,_|\_, \___|_| |_|  |_\__,_|_||_\__,_\__, \___|_|
               |__/                              |___/

     PlayerManager-Free  v1.2.0  ·  by aloramia  ·  Paper 26.3
     Panel:  http://localhost:8080
     Setup code:  XXXXX-XXXXX
   ```

4. Open the panel URL, enter the setup code, and choose your owner username
   and password (3–32 characters for the username, 10+ for the password).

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

Downgrading is not supported past minor versions: migrations are forward-only.

## Uninstalling

Stop the server, delete the jar, restart. That's it — the plugin registers no
persistent world changes. Delete `plugins/PlayerManager-Free/` too if you want
the panel data gone. Punishments the plugin applied through Paper's ban lists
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
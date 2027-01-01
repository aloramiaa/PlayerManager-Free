# Self-update & the console

Two quality-of-life systems: the plugin keeps itself up to date, and the
console finally looks like it. The same jar works on every supported server,
and the updater knows your server's version.

## Auto-update

On startup (about three seconds in, after the banner), the plugin asks the
latest-release endpoint for a newer version. If there is one, it downloads
the jar, **verifies it**, stages it, and installs it. A restart runs the new
version.

The flow, step by step:

1. **Check** — `GET` the release endpoint (GitHub by default) with a proper
   user agent. Drafts and prereleases are ignored; the asset named
   `PlayerManager-Free-<version>.jar` is preferred, any `.jar` asset is an
   acceptable fallback.
2. **Compare** — semantic-ish version comparison (`1.2.0` beats `1.1.9`;
   missing components count as zero; pre-release suffixes order below the
   plain release). Equal or older? Nothing happens, you get
   `Up to date — v2.0.0 is the latest release.`
3. **Download** — the asset is fetched to
   `plugins/PlayerManager-Free/updates/incoming-<version>.tmp` with a 32 MB
   safety cap.
4. **Verify** — the file must be a readable zip whose `paper-plugin.yml` (or
   `plugin.yml`) declares *exactly* the expected version, and whose embedded
   `compatibility.yml` must cover your server version. Truncated downloads,
   HTML error pages, wrong artifacts and releases that don't support your
   server all fail here — before anything on disk is touched.
5. **Stage** — verified jars move to `updates/staged-<version>.jar`.
6. **Install** — the running jar is kept as `<name>.jar.bak` and the staged
   jar moves into `plugins/PlayerManager-Free-<version>.jar`. If the platform
   refuses the swap (a locked jar on Windows), the update stays staged and is
   retried on shutdown and on the next startup. Every failure path leaves a
   loadable jar on disk — the update can never brick the plugin.

After a successful install the console says
`v2.0.0 installed on disk — restart the server to run it.` Restart whenever
it suits you.

### Commands

```text
/playermanager update
```

Runs the same check on demand (console or in-game with
`playermanager.admin`) and reports the result. Useful right after publishing
a release, or when you suspect the startup check was too early.

### Configuration

```yaml
updates:
  enabled: true        # check on startup (also enables /playermanager update)
  auto-install: true   # false = only tell you an update exists
  api-url: "https://api.github.com/repos/aloramiaa/PlayerManager-Free/releases/latest"
```

- `auto-install: false` turns the updater into a notify-only channel.
- `api-url` exists for local mirrors: plain HTTP is accepted **only** for
  loopback hosts (`127.0.0.1`, `localhost`, `::1`) — anything else must be
  HTTPS. That is enforced in code, not convention.
- `enabled: false` disables everything except the manual command, which then
  also does nothing.

### Compatibility note

Releases of this plugin are **universal jars**: every v2.x release supports
Paper 1.20 through 26.4.1, embeds the matching Java 17 bytecode, and carries
an embedded `compatibility.yml`. The updater checks that metadata against
your running server version before installing — if a future release ever
drops support for your server version, the update is rejected, the current
jar is kept, and the console says so. Staged leftovers are re-validated on
every startup and shutdown the same way.

In other words: installing an update can never swap in a jar that doesn't
support your server. You still always get the latest release (the updater
uses GitHub's latest *stable* release), it just has to be compatible first.

**Upgrading from before v1.3.1:** v1.3.1 moved Minecraft item icons to
runtime extraction behind the hard `assets.accept-download` EULA gate. If
your `config.yml` has no `assets:` section, the plugin disables itself (and
the web panel does not start) until you add:

```yaml
assets:
  accept-download: true
```

and restart. The console prints the same instructions. This is intentional —
nothing else runs while the gate is closed.

### What the updater will never do

- Run anything from the downloaded jar before you restart.
- Install over a failed verification.
- Install a release whose compatibility metadata doesn't cover your server
  version — the current jar stays.
- Delete the previous jar without keeping it as `.bak`.
- Phase home, phone a license server, or track anything. The updater's only
  network calls are the release check and the jar download you configured.
  (Separately, runtime icon extraction contacts Mojang only when
  `assets.accept-download: true`; see
  [Item icons and the EULA](INSTALLATION.md#item-icons-and-the-eula).)

## The console banner

Startup now opens with the wordmark in an ember gradient, followed by the
version, panel URL and (on first run) the one-time setup code:

```text
 ___ _                   __  __
| _ \ |__ _ _  _ ___ _ _|  \/  |__ _ _ _  __ _ __ _ ___ _ _
|  _/ / _` | || / -_) '_| |\/| / _` | ' \/ _` | '_/ -_) '_|
|_| |_\__,_|\_, \___|_| |_|  |_\__,_|_||_\__,_\__, \___|_|
            |__/                              |___/

  PlayerManager-Free  v2.0.0  ·  by aloramia  ·  Paper 26.3
  Panel:  http://localhost:8080
  Setup code:  XXXXX-XXXXX
```

Details worth knowing:

- **Truecolor only when a real terminal is attached.** Run under `nohup`,
  systemd or a pipe and the output is plain text — log files stay clean.
- **Staged reveal** — by default the banner prints line by line (~70 ms per
  line) after the plugin is up. Set `terminal.animation: false` to print it
  all at once.
- The banner is decorative and asynchronous: it never delays startup, and a
  broken console can't break the plugin.

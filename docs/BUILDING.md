# Building from source

## Requirements

- **Java 25** (the Gradle wrapper downloads Gradle 9.x and everything else)
- Git, for the source

## Commands

```bash
./gradlew build        # compile + test + shadowJar into build/libs/
./gradlew test         # unit tests only
./gradlew shadowJar    # just the plugin jar
```

The artifact is `build/libs/PlayerManager-Free-<version>.jar` — a single
self-contained jar (SQLite driver, Gson, the web panel and font are shaded
in). Minecraft item icons are not bundled; the plugin extracts them at
runtime from the official client jar (see [Item icons and the EULA](INSTALLATION.md#item-icons-and-the-eula)).

## Project layout

```text
src/main/java/dev/aloramia/playermanager/
├── PlayerManagerPlugin.java   lifecycle, wiring, schedulers, commands
├── actions/                   action rules, service, pending queue, backups, join listener
├── assets/                    runtime icon extraction, client jar download, tints, icon catalog
├── auth/                      accounts, PBKDF2, sessions, setup codes, rate limiting, staff
├── config/                    config.yml parsing + validation
├── db/                        SQLite (WAL), serialized access, versioned migrations
├── inventory/                 rules, service, snapshots, item codec
├── live/                      chat capture + persistence
├── moderation/                punishments, notes, audit, IP tracking, rules, enforcement listener
├── player/                    directory, session listener
├── reports/                   report service, Discord webhook
├── server/                    status capture
├── skin/                      Mojang skin fetch + cache, placeholders
├── stats/                     rules, reader, snapshots, service, listener
└── web/                       HTTP server, router, routes, SSE, JSON helpers

src/main/resources/
├── web/                       the panel: plain ES modules, CSS, bundled Inter font,
│                              vendored skinview3d/Three.js (MIT, notices included), favicon
├── db/migrations/             V1..V7 SQL migrations
├── config.yml                 defaults, written on first start
└── paper-plugin.yml           plugin metadata

scripts/test-server.sh         local Paper test server helper
```

## Tests

`./gradlew test` runs the JUnit 5 suite — hashing, sessions, setup codes,
rate limiting, migrations, skin URL validation, icon extraction (models,
tints, special models, potion variants), asset download/verification/index
reuse, icon route containment, config defaults, moderation rules, action
rules/queue/backups, inventory rules/snapshots, stats rules/snapshots, chat
retention and sanitizing, staff protection, permissions. The suite is
designed to run without a server: pure rules, in-memory HTTP fixtures and
real temp-file SQLite databases.

## Local test server

```bash
scripts/test-server.sh prepare   # download Paper 26.3 build 278, install the current jar
scripts/test-server.sh run       # prepare, then start in the foreground
```

Defaults: panel `http://127.0.0.1:18080`, game port `25575`, 1536M heap.
Override with `PANEL_PORT`, `GAME_PORT`, `MEMORY`. Offline mode, flat world,
disposable — everything lives in the git-ignored `.server/` directory.

The generated disposable config sets `assets.accept-download: true` (like the
test server's `eula=true`) so runtime icons work out of the box. Set
`ASSETS_ACCEPT_DOWNLOAD=false` when preparing or delete the `.server` config
to test the closed EULA gate; the console prints the upgrade guidance and the
panel stays off.

## Vendored assets & licenses

- **Minecraft item icons** — no Mojang texture assets are redistributed;
  icons are extracted at runtime from the official client jar with the
  user's explicit EULA acceptance (`assets.accept-download`)
- **skinview3d** 3.4.2 (bundles Three.js 0.188.0) — MIT, notices in
  `src/main/resources/web/assets/vendor/`
- **Inter** variable font — SIL Open Font License, license text bundled next
  to the font file
- Everything else (SQLite JDBC, Gson, Paper API, Gradle, Shadow, JUnit) via
  standard repositories

## Releasing

1. Bump `version` in `gradle.properties`.
2. `./gradlew clean build` — confirm the suite passes.
3. Update the README roadmap, docs and release notes.
4. Tag `v<version>`, build the jar, attach it to the GitHub release with the
   SHA-256 of the jar.
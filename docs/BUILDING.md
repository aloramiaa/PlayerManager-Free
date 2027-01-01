# Building from source

## Requirements

- **Java 17 or newer** — the Gradle wrapper (which downloads Gradle 9.x) runs
  on Java 17+, and the plugin is compiled to Java 17 bytecode so the same
  jar loads on Java 17, 21 and 25. A newer JDK (21/25) is required to *run*
  newer Paper versions, not to build.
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

The jar is kept small on purpose: the `verifyJarSize` step (part of
`./gradlew build`) fails when it exceeds `maxJarSizeMb` (default 12 MB in
`gradle.properties`). Hangar rejects uploads over 21 MB, and the v2.1.0 jar
briefly blew past that because SQLite JDBC bundled natives for every
platform — the shadow jar now ships only the supported ones (Linux glibc +
musl, Windows x86_64, macOS). If you bump a dependency and the guard trips,
check what it added before raising the limit.

## Project layout

```text
src/main/java/dev/aloramia/playermanager/
├── PlayerManagerPlugin.java   lifecycle, wiring, schedulers, commands
├── SelfTest.java              built-in cross-version self-test (-Dplayermanager.selftest=true)
├── actions/                   action rules, service, pending queue, backups, join listener
├── assets/                    runtime icon extraction, client jar download, tints, icon catalog
├── auth/                      accounts, PBKDF2, sessions, setup codes, rate limiting, staff
├── commands/                  Bukkit Command implementations (/playermanager, /report)
├── compat/                    cross-version layer: server version, attributes, potions, registries, threads
├── config/                    config.yml parsing + validation
├── db/                        SQLite (WAL), serialized access, versioned migrations
├── inventory/                 rules, service, snapshots, item codec
├── live/                      chat capture + persistence
├── logs/                      optional CoreProtect integration (hook, service, pure helpers)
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
├── paper-plugin.yml           plugin metadata (Paper native descriptor)
├── plugin.yml                 metadata mirror for descriptor verification by the updater
└── compatibility.yml          generated: supported server range + minimum Java (updater gate)

scripts/test-server.sh         local Paper test server helper
```

## Tests

`./gradlew test` runs the JUnit 6 suite — hashing, sessions, setup codes, and the logs helpers (type parsing, CSV escaping, time normalization) among others,
rate limiting, migrations, skin URL validation, icon extraction (models,
tints, special models, potion variants, legacy and modern client layouts),
asset download/verification/index reuse, icon route containment, config
defaults, moderation rules, action rules/queue/backups, inventory
rules/snapshots, stats rules/snapshots, chat retention and sanitizing, staff
protection, permissions. The suite is designed to run without a server:
pure rules, in-memory HTTP fixtures and real temp-file SQLite databases.

For real-server verification the plugin carries a **built-in self-test**
(`SelfTest.java`). Boot a Paper server with
`-Dplayermanager.selftest=true` and the plugin exercises the version-
sensitive surfaces against the live server — potion metadata and variants,
armor trims, shulker contents, name/lore round-trips, enchantments,
damage/unbreakable, encode/decode serialization, registries, the max-health
attribute, command registration and the compat executors — then logs one
`[SelfTest] PASS/FAIL` line per check and a final
`[SelfTest] SELF-TEST PASSED|FAILED` summary. Every v2 release is validated
this way on real Paper servers across the full support matrix before tagging:
1.20.1, 1.20.4 (Java 17), 1.20.6, 1.21.1, 1.21.4, 1.21.11 (Java 21), 26.3
and 26.4.1 (Java 25).

## Local test server

```bash
scripts/test-server.sh prepare   # download Paper 26.3 build 278, install the current jar
scripts/test-server.sh run       # prepare, then start in the foreground
```

Defaults: panel `http://127.0.0.1:18080`, game port `25575`, 1536M heap.
Override with `PANEL_PORT`, `GAME_PORT`, `MEMORY`. Offline mode, flat world,
disposable — everything lives in the git-ignored `.server/` directory. The
helper pins Paper 26.3; the cross-version matrix above is done with the same
recipe pointed at each Paper line from the Fill API.

The generated disposable config sets `assets.accept-download: true` (like the
test server's `eula=true`) so runtime icons work out of the box. Set
`ASSETS_ACCEPT_DOWNLOAD=false` when preparing or delete the `.server` config
to test the first-run setup mode: the console prints the setup code, and the
panel answers only the wizard/sign-in/settings endpoints until the wizard
completes.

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

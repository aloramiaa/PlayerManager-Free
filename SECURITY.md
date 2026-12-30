# Security policy

## Supported versions

| Version | Supported |
| --- | --- |
| 1.1.x | ✅ |
| < 1.1 | ❌ |

## Reporting a vulnerability

**Please do not open a public issue for security problems.**

Use GitHub's private reporting: open the **Security** tab of this repository
and click *"Report a vulnerability"* (draft a GitHub security advisory). If
that option is unavailable, contact the maintainer through the GitHub profile
on the repository and agree on a private channel first.

You'll get an acknowledgement as soon as possible. Please give maintainers a
reasonable window to ship a fix before any public disclosure, and credit is
offered (never required) in the advisory.

## Design assumptions

The panel is built on a few deliberate assumptions — know them before you
expose it:

- **It is a local tool first.** It binds `127.0.0.1` by default, has no TLS of
  its own, and does not trust `X-Forwarded-For`. Expose it only through a
  reverse proxy with HTTPS, or a tunnel (Tailscale, SSH). Rate limits see the
  proxy address in that setup.
- **The server config file is trusted.** `config.yml` (including the Discord
  webhook URL) is read from the server's plugin folder. Anyone who can edit
  files on your server can already do anything — the panel adds no path that
  isn't already theirs.
- **Panel accounts ≠ Minecraft accounts.** Access to the panel is a staff
  decision, enforced per endpoint on the server.

## What's in place (1.1.1)

- One-time console setup code; no default credentials; the code dies after
  first use.
- The owner account is protected at the service layer: it cannot be deleted,
  disabled, re-roled or password-reset through staff management, and the role
  name `owner` is reserved. Owners change their own password via a
  verified self-service endpoint.
- PBKDF2-HMAC-SHA256 (600k iterations, 16-byte salt, constant-time compare)
  with dummy verification on unknown usernames.
- Sessions: 32-byte random tokens, SHA-256-hashed at rest, `HttpOnly` +
  `SameSite=Strict` (+`Secure` when configured), sliding expiry, logout and
  password change kill other sessions and close live streams.
- Constant-time CSRF header check on every mutating request; strict CSP with
  no inline scripts; `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy:
  no-referrer`, COOP/CORP same-origin; security headers applied last so no
  route can weaken them.
- Per-IP and per-account login rate limits, a setup limiter, and scheduled
  pruning of sessions and limiter state.
- Server-side permission checks on every endpoint; sensitive reads (player IPs,
  punishment history, notes, audit log, action queues) require the moderation
  view permission.
- Input validation everywhere: bounded request bodies (64 KB), JSON content
  type enforcement, validated UUIDs, clamped ranges, parameterized SQL,
  server-built file paths.
- Skin fetches locked to `https://*.minecraft.net`, no redirects, 512 KB cap,
  image dimension validation, per-player failure backoff.
- Mutes enforced on chat **and** private-message commands; join bans checked
  pre-login against UUID-keyed profile bans and observed-address IP bans.
- Destructive actions are audited (append-only) and backed up before they run.

## Out of scope

- Vulnerabilities in Paper, SQLite, the vendored JS libraries, or Discord —
  report those upstream (all are current and license-noted in the repo).
- Issues that require an attacker to already control the server's files,
  console or config.
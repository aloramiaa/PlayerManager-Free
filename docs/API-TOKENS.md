# API tokens

Bearer tokens let scripts, bots and CI talk to the panel's HTTP API without
a signed-in session. A token is scoped to a subset of the permissions of the
account that created it — it can never exceed them.

## Creating a token

1. Sign in as any account holding `playermanager.staff.manage`.
2. Go to **Staff → API Tokens** and click **New token**.
3. Pick a name, tick the scopes you want (grouped picker — the same one the
   role editor uses), and choose an expiry.
4. Copy the raw token from the dialog. It is shown **once**; only a hash is
   stored, so it cannot be recovered afterwards.

The creator's `*` wildcard is the only way to mint a `*`-scoped token, and
only one caller can see it at creation time.

## Using a token

```bash
curl -H "Authorization: Bearer pmf_…" \
  http://127.0.0.1:8080/api/live/chat?after=0&limit=10
```

- No cookie is involved, so **CSRF is not applied** — the `X-CSRF-Token`
  header is only needed for cookie-authenticated mutating calls.
- The token's scope is applied exactly like a role: a `playermanager.
  moderation.view`-only token gets `403` on anything else, including token
  management itself.
- Expiry and revocation are both enforced server-side on every request
  (`401` once either kicks in).

## Token hygiene

- The list shows `last used at` / `last used IP` (recorded at most once per
  minute) — review it occasionally and revoke tokens nobody uses.
- Revoke a token with the **Revoke** button; the effect is immediate.
- Rotate long-lived tokens: create the replacement, update your scripts,
  then revoke the old one.
- Tokens are named after their purpose (`status-page`, `backup-verify`) —
  a name is much easier to audit than an opaque id.

## Where tokens cannot go

- They cannot grant `*` unless the creator holds `*`.
- They cannot grant a permission the creator does not have.
- They are rejected on every endpoint before the handler runs if revoked,
  expired, or unknown.

See [API.md](API.md) for the full endpoint reference and
[STAFF-AND-ROLES.md](STAFF-AND-ROLES.md) for how scopes compare to roles.

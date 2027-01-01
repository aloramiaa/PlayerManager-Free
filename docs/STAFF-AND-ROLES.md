# Staff accounts & roles

The panel has its own account system, separate from Minecraft accounts. One
owner plus as many staff accounts as you want, each wearing a role.

## Accounts

- **Owner** — created during first-run setup with the one-time console code.
  Always holds the `*` wildcard. Changes its own password through the
  signed-in session (`POST /api/session/password`, verifies the current
  password, closes every other session).
- **Staff** — created by anyone holding `playermanager.staff.manage`. Username
  (3–32 chars: letters, numbers, dots, dashes, underscores), password (10+),
  display name, role. Accounts can be disabled (instant lockout — existing
  sessions die on their next request) and deleted.

Passwords are hashed with PBKDF2-HMAC-SHA256 at 600,000 iterations with
per-password salts. Login is rate-limited per IP and per IP+username, and
unknown usernames still run a dummy verification so timing doesn't leak
accounts.

## Roles

A role is a name plus a permission list. Assign a role when creating or
editing an account. Permission changes take effect on the account's **next
panel request** — sessions resolve their role's permissions live, so demoting
someone is immediate in practice.

The role dialog has two ways to grant permissions: a **grouped picker**
(checkboxes organized by area, with the raw key under each label — disabled
entries are permissions you do not hold yourself, so you cannot grant what
you do not have) and an **Advanced** mode for pasting a comma-separated list.
The same picker feeds the token scope selector.

Role names: 1–32 characters, letters/numbers/spaces/dots/dashes/underscores.
The name **`owner` is reserved** — the owner permission set is hardcoded to
`*` and cannot be handed out through a role.

## Owner protections

The owner account is deliberately untouchable through staff management:

- it cannot be **deleted**,
- it cannot be **disabled**,
- its **role cannot be changed** (so it can't be demoted or escalated),
- its **password cannot be reset** by anyone — only the owner themself, via
  the signed-in self-service change.

These aren't UI hints; the service layer rejects every attempt, and the role
name reservation closes the "create a role called owner" escalation. If the
owner is truly locked out, the only path is the documented
[data.db reset](FAQ.md#i-lost-the-owner-password-what-now).

## Permissions

Every permission is checked server-side on every endpoint. Full list:

**Moderation** — `playermanager.moderation.view` (pages, chat, reports inbox,
audit, punishments, notes, IPs), `.kick`, `.warn`, `.mute`, `.ban`, `.ipban`,
`.pardon`, `.op`, `.whitelist`, `.notes`

**Player actions** — `playermanager.actions.message`, `.teleport`,
`.gamemode`, `.kill`, `.heal`, `.feed`, `.give`, `.effects`, `.vitals`,
`.inventory`, `.wipe`, `.stats.reset`, `.advancements.reset`, `.restore`
(read/apply backups)

**Inventory** — `playermanager.inventory.view`, `playermanager.inventory.edit`

**Stats** — `playermanager.stats.view`

**Staff & live** — `playermanager.staff.manage` (accounts + roles),
`playermanager.console` (console sender, when `console.enabled` is true)

**Economy & integrations** — `playermanager.economy.view` (balance card on
profiles, Vault), `playermanager.actions.economy` (give/take money — audited
with both balances), `playermanager.luckperms.view` (groups card on profiles)

**Players** — `playermanager.report` (the in-game `/report` command; ops have
it by default)

A tiered setup works out of the box: give a Moderator role
`playermanager.economy.view` and it can read balances but not move money —
only accounts with `playermanager.actions.economy` can give or take. The
Settings page is owner-only by design and does not appear in role pickers.

Matching is exact — `playermanager.moderation.view` does not imply
`.kick`. The only wildcard is the owner's `*`.

## Managing roles safely

- **Renaming a role** follows every account assigned to it — assignments are
  updated in the same transaction, nobody silently loses permissions.
- **Deleting a role** is refused while any account still wears it; move them
  first. The message tells you how many.
- The owner role cannot be deleted (it doesn't exist as a row — it's
  hardcoded).

## Sessions

Random 32-byte token in an `HttpOnly`, `SameSite=Strict` cookie (`Secure` when
configured); only the SHA-256 hash is stored. Lifetime is `web.session-hours`
(default 12, sliding). A password change kills every other session for that
account. Logout deletes the session row and closes its live SSE streams.

The owner can see every live session (device, IP, last seen, expiry; their
own marked) and revoke any of them on the **Security** page, along with the
tail of failed sign-in attempts.

## API tokens

Panel integrations can authenticate with bearer tokens instead of a session
— same permission model, scoped to a subset of the creator's role. Managed
on the **Staff** page or over `/api/tokens`; see
[API tokens](API-TOKENS.md). Tokens are not sessions: they carry no CSRF,
cannot change your password, and can never exceed the creator's permissions.

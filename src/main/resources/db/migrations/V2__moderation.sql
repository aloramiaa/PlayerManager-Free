CREATE TABLE punishments (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    type TEXT NOT NULL,
    target_uuid TEXT NOT NULL,
    target_name TEXT NOT NULL,
    reason TEXT NOT NULL DEFAULT '',
    staff_account_id INTEGER REFERENCES accounts(id) ON DELETE SET NULL,
    staff_name TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    expires_at INTEGER,
    revoked_at INTEGER,
    revoked_by TEXT
);

CREATE INDEX idx_punishments_target ON punishments(target_uuid, created_at);
CREATE INDEX idx_punishments_state ON punishments(type, revoked_at, expires_at);

CREATE TABLE staff_notes (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    target_uuid TEXT NOT NULL,
    author_account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    author_name TEXT NOT NULL,
    body TEXT NOT NULL,
    created_at INTEGER NOT NULL
);

CREATE INDEX idx_staff_notes_target ON staff_notes(target_uuid, created_at);

CREATE TABLE audit_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    created_at INTEGER NOT NULL,
    actor_account_id INTEGER,
    actor_name TEXT NOT NULL,
    action TEXT NOT NULL,
    target_uuid TEXT,
    target_name TEXT,
    detail TEXT
);

CREATE INDEX idx_audit_created ON audit_log(created_at);
CREATE INDEX idx_audit_target ON audit_log(target_uuid, created_at);

CREATE TABLE player_ips (
    player_uuid TEXT PRIMARY KEY,
    ip TEXT NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE INDEX idx_player_ips_ip ON player_ips(ip);
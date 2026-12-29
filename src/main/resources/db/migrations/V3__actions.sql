CREATE TABLE pending_actions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    target_uuid TEXT NOT NULL,
    target_name TEXT NOT NULL,
    action TEXT NOT NULL,
    payload TEXT NOT NULL DEFAULT '{}',
    actor_account_id INTEGER REFERENCES accounts(id) ON DELETE SET NULL,
    actor_name TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    resolved_at INTEGER,
    status TEXT NOT NULL DEFAULT 'PENDING',
    error TEXT
);

CREATE INDEX idx_pending_actions_target ON pending_actions(target_uuid, status, id);

CREATE TABLE backups (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    target_uuid TEXT NOT NULL,
    target_name TEXT NOT NULL,
    kind TEXT NOT NULL,
    actor_name TEXT NOT NULL,
    file_name TEXT,
    status TEXT NOT NULL DEFAULT 'queued',
    created_at INTEGER NOT NULL
);

CREATE INDEX idx_backups_target ON backups(target_uuid, created_at);

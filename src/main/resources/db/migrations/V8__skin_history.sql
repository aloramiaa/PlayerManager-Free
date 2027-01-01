CREATE TABLE IF NOT EXISTS skin_history (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    uuid TEXT NOT NULL,
    texture_url TEXT NOT NULL,
    texture_hash TEXT NOT NULL,
    model TEXT,
    source TEXT NOT NULL,
    first_seen_at INTEGER NOT NULL,
    last_seen_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_skin_history_uuid ON skin_history(uuid, last_seen_at);
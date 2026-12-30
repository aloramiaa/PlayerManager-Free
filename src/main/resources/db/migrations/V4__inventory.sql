CREATE TABLE inventory_snapshots (
    target_uuid TEXT PRIMARY KEY,
    data TEXT NOT NULL,
    captured_at INTEGER NOT NULL
);

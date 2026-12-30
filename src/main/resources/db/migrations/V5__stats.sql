CREATE TABLE player_stats (
    player_uuid TEXT PRIMARY KEY,
    captured_at INTEGER NOT NULL,
    world TEXT,
    x REAL,
    y REAL,
    z REAL,
    yaw REAL,
    pitch REAL,
    spawn_world TEXT,
    spawn_x REAL,
    spawn_y REAL,
    spawn_z REAL,
    kills INTEGER NOT NULL DEFAULT 0,
    deaths INTEGER NOT NULL DEFAULT 0,
    mob_kills INTEGER NOT NULL DEFAULT 0,
    distance_cm INTEGER NOT NULL DEFAULT 0,
    blocks_mined INTEGER NOT NULL DEFAULT 0,
    items_used INTEGER NOT NULL DEFAULT 0,
    items_picked_up INTEGER NOT NULL DEFAULT 0,
    advancements_completed INTEGER NOT NULL DEFAULT 0,
    advancements_total INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_player_stats_kills ON player_stats(kills DESC);
CREATE INDEX idx_player_stats_deaths ON player_stats(deaths DESC);
CREATE INDEX idx_player_stats_mob_kills ON player_stats(mob_kills DESC);
CREATE INDEX idx_player_stats_blocks_mined ON player_stats(blocks_mined DESC);
CREATE INDEX idx_player_stats_distance ON player_stats(distance_cm DESC);
CREATE INDEX idx_player_stats_items_used ON player_stats(items_used DESC);
CREATE INDEX idx_player_stats_items_picked_up ON player_stats(items_picked_up DESC);
CREATE INDEX idx_player_stats_advancements ON player_stats(advancements_completed DESC);

CREATE TABLE player_advancements (
    player_uuid TEXT NOT NULL,
    advancement_key TEXT NOT NULL,
    title TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    icon TEXT NOT NULL DEFAULT '',
    frame TEXT NOT NULL DEFAULT 'TASK',
    first_seen INTEGER NOT NULL,
    PRIMARY KEY (player_uuid, advancement_key)
);

CREATE INDEX idx_player_advancements_first_seen ON player_advancements(player_uuid, first_seen);

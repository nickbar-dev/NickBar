CREATE TABLE IF NOT EXISTS ranking_cover_cache (
    track_key TEXT PRIMARY KEY,
    candidates TEXT NOT NULL,
    expires_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS ranking_cover_lookup_limit (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    next_lookup_at INTEGER NOT NULL
);

INSERT OR IGNORE INTO ranking_cover_lookup_limit (id, next_lookup_at) VALUES (1, 0);

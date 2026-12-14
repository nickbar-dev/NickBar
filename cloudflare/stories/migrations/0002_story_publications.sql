CREATE TABLE story_publications (
    id TEXT PRIMARY KEY NOT NULL,
    published_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL,
    cards TEXT NOT NULL,
    audio_title TEXT,
    audio_artist TEXT,
    audio_duration INTEGER,
    audio_data TEXT
);

CREATE INDEX story_publications_expiry ON story_publications (expires_at);

INSERT INTO story_publications (id, published_at, expires_at, cards)
SELECT id, published_at, expires_at, cards FROM official_story
WHERE expires_at > unixepoch() * 1000;

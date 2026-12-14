ALTER TABLE story_publications ADD COLUMN author_name TEXT;

CREATE TABLE story_likes (
    story_id TEXT NOT NULL REFERENCES story_publications(id) ON DELETE CASCADE,
    discord_id TEXT NOT NULL,
    display_name TEXT NOT NULL,
    liked_at INTEGER NOT NULL,
    PRIMARY KEY (story_id, discord_id)
);

CREATE INDEX story_likes_order ON story_likes (story_id, liked_at DESC, discord_id);

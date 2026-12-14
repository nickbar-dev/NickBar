-- NULL identifies official publications, including all stories from earlier APKs.
ALTER TABLE story_publications ADD COLUMN author_discord_id TEXT;

CREATE INDEX story_publications_author
    ON story_publications (author_discord_id, expires_at);

CREATE TABLE story_reports (
    story_id TEXT NOT NULL REFERENCES story_publications(id) ON DELETE CASCADE,
    reporter_discord_id TEXT NOT NULL,
    reason TEXT NOT NULL CHECK (reason IN ('harmful', 'harassment', 'spam', 'privacy', 'other')),
    created_at INTEGER NOT NULL,
    dismissed INTEGER NOT NULL DEFAULT 0 CHECK (dismissed IN (0, 1)),
    PRIMARY KEY (story_id, reporter_discord_id)
);

CREATE INDEX story_reports_reporter ON story_reports (reporter_discord_id, created_at);

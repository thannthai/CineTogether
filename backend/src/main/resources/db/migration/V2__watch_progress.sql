-- Continue watching (FR-MOV-06): how far each user has watched each movie they have not finished. One row per user and movie, holding
-- the last episode watched. The title and the poster are kept with it so the list needs no call to the movie provider.
-- The rules (30 seconds in, 95 % is the end, 50 movies per user) are in the application, not here; the CHECKs only keep the rows sane.
CREATE TABLE watch_progress
(
    user_id             UUID                     NOT NULL,
    provider_key        VARCHAR(50)              NOT NULL,
    movie_external_id   VARCHAR(255)             NOT NULL,
    episode_external_id VARCHAR(255)             NOT NULL,
    position_ms         BIGINT                   NOT NULL,
    duration_ms         BIGINT                   NOT NULL,
    title               VARCHAR(300)             NOT NULL,
    original_title      VARCHAR(300),
    poster_url          VARCHAR(1000),
    episode_title       VARCHAR(200),
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT pk_watch_progress PRIMARY KEY (user_id, provider_key, movie_external_id),
    CONSTRAINT fk_watch_progress_user FOREIGN KEY (user_id) REFERENCES app_users (id) ON DELETE CASCADE,
    CONSTRAINT ck_watch_progress_duration_positive CHECK (duration_ms > 0),
    CONSTRAINT ck_watch_progress_position_in_range CHECK (position_ms >= 0 AND position_ms <= duration_ms),
    CONSTRAINT ck_watch_progress_title_not_blank CHECK (btrim(title, E' \t\r\n') <> '')
);

-- The list of a user, most recently watched first.
CREATE INDEX ix_watch_progress_user_updated ON watch_progress (user_id, updated_at DESC);

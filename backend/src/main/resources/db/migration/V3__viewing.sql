-- What users watch (FR-MOV-07 and FR-MOV-08): who has seen which movie (for the list of the most watched), how long each user watched on each
-- day, and the totals and streaks worked out from it. The rules (30 seconds of play make a view, a minute makes a day count, the streak) are in
-- the application, not here; the CHECKs only keep the rows sane. All of it is private to its user, except the count of people per movie.

-- One row per user and movie: seen at least once. The title and the poster are kept so the list needs no call to the movie provider.
CREATE TABLE movie_views
(
    user_id           UUID                     NOT NULL,
    provider_key      VARCHAR(50)              NOT NULL,
    movie_external_id VARCHAR(255)             NOT NULL,
    first_viewed_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    last_viewed_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    title             VARCHAR(300)             NOT NULL,
    original_title    VARCHAR(300),
    poster_url        VARCHAR(1000),

    CONSTRAINT pk_movie_views PRIMARY KEY (user_id, provider_key, movie_external_id),
    CONSTRAINT fk_movie_views_user FOREIGN KEY (user_id) REFERENCES app_users (id) ON DELETE CASCADE,
    CONSTRAINT ck_movie_views_last_not_before_first CHECK (last_viewed_at >= first_viewed_at),
    CONSTRAINT ck_movie_views_title_not_blank CHECK (btrim(title, E' \t\r\n') <> '')
);

-- The people per movie: the list of the most watched counts these.
CREATE INDEX ix_movie_views_movie ON movie_views (provider_key, movie_external_id);

-- The raw data: the seconds a user really watched on each day. Everything else about time can be worked out from it again.
CREATE TABLE user_watch_days
(
    user_id UUID    NOT NULL,
    day     DATE    NOT NULL,
    seconds INTEGER NOT NULL,

    CONSTRAINT pk_user_watch_days PRIMARY KEY (user_id, day),
    CONSTRAINT fk_user_watch_days_user FOREIGN KEY (user_id) REFERENCES app_users (id) ON DELETE CASCADE,
    CONSTRAINT ck_user_watch_days_seconds CHECK (seconds >= 0 AND seconds <= 86400)
);

-- Worked out in advance from the days: one row per user. The row is also the lock that serialises the beats of one user.
CREATE TABLE user_watch_stats
(
    user_id           UUID                     NOT NULL,
    total_seconds     BIGINT                   NOT NULL DEFAULT 0,
    current_streak    INTEGER                  NOT NULL DEFAULT 0,
    longest_streak    INTEGER                  NOT NULL DEFAULT 0,
    last_active_day   DATE,
    last_heartbeat_at TIMESTAMP WITH TIME ZONE,

    CONSTRAINT pk_user_watch_stats PRIMARY KEY (user_id),
    CONSTRAINT fk_user_watch_stats_user FOREIGN KEY (user_id) REFERENCES app_users (id) ON DELETE CASCADE,
    CONSTRAINT ck_user_watch_stats_numbers CHECK (total_seconds >= 0 AND current_streak >= 0 AND longest_streak >= current_streak)
);

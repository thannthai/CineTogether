-- The list of the most watched shows a movie like every other list: with its year and its type. Rows made before this have neither (null) until
-- the next time somebody watches the movie.
ALTER TABLE movie_views
    ADD COLUMN release_year SMALLINT,
    ADD COLUMN movie_type VARCHAR(6),
    ADD CONSTRAINT ck_movie_views_release_year CHECK (release_year IS NULL OR (release_year >= 1900 AND release_year <= 2100)),
    ADD CONSTRAINT ck_movie_views_movie_type CHECK (movie_type IS NULL OR movie_type IN ('MOVIE', 'SERIES'));

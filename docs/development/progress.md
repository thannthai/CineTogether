# CineTogether — Development Progress

## Current Phase

Watch Party and its extras are implemented and tested (backend 981 and frontend 272 tests on 2026-12-14): rooms, public rooms, WebSocket and synchronized playback, chat, the sweeper, the pause rule, camera and
microphone through LiveKit (phase 7, 2026-12-13), and the hardening from the audit of 2026-12-14 (details further down). What is left needs the user: put the three `LIVEKIT_*` variables on Render, push and deploy (the first deploy applies the migrations `V2` to `V4`), and the
manual checks with several real people on the deployed site: two people in one room, kick and transfer, losing the network, a restart with rooms open, sound and the call's end cases, phones and Safari; plus the checks of the 7.4 list in `watch-party-plan.md`. The Watch Party milestone boxes below stay
unchecked until they are done. Watch Alone is feature complete (2026-11-27) and deployed (2026-11-28, see "Deployment and polish"); the Authentication and Movie Catalog & Watch Alone milestone boxes stay unchecked until the manual checks under "Still to check" are done.
Still open from the audit: two backend instances overlapping while deploying (to check on Render), and the load numbers on the real free plan (the container test of 2026-12-14 is a lower bound).

## Milestones

- [x] Planning & Design
- [x] Development Environment Setup
- [ ] Authentication & User Profile
- [ ] Movie Catalog & Watch Alone
- [ ] Watch Party Room Management
- [ ] Public Room Discovery & Preview
- [ ] WebSocket & Synchronized Playback
- [ ] Realtime Chat & Connection Recovery
- [ ] Integration Testing & Deployment

## Completed

- Initial Flyway migration `V1__initial_schema.sql` created: `app_users`, `watch_rooms`, `room_memberships`,
  `room_playback_states`, `room_chat_messages`, with the constraints and indexes from `docs/design/database.md`.
- Applied to the local PostgreSQL 17 database through the application (Flyway reported version 1 applied); resulting
  schema inspected and 36 constraint behaviour checks passed (rolled back, no data left behind).
- Backend `application.yaml` now configures the datasource, `ddl-auto: validate`, and Flyway.
- PostgreSQL Compose configuration moved to `backend/compose.yaml` with a pinned project name; the existing container
  and `cinetogether_postgres_data` volume were reused unchanged, the redundant root `docker-compose.yaml` was removed,
  and the `spring-boot-docker-compose` dependency was removed so Spring Boot never starts a second database.
- Supabase Auth environment verified (see `setup.md`): React variables present (project URL and `sb_publishable_`
  key, no secret keys); the project signs with asymmetric ES256 (JWKS has an EC P-256 key); Spring Resource Server
  configured (`issuer-uri`, `jwk-set-uri`, `jws-algorithms: ES256`) and confirmed with forged tokens. A typo in the
  backend `SUPABASE_URL` was fixed. Env files are git-ignored and placeholder templates were added for backend and
  frontend. `./gradlew test` passes.
- React + Vite + TypeScript initialized directly in `frontend/` (npm, React 19, Vite 8, oxlint; no extra libraries).
  Verified: `npm install` (0 vulnerabilities), `npm run lint`, `npm run build`, `npm run dev` serving the app on
  `http://localhost:5173`, and the three `VITE_*` variables reaching the browser code with no backend-only values or
  secret keys in the bundle. `.env.local` was preserved and stays git-ignored.
- Frontend-to-backend connectivity verified in a real browser (`reachable (HTTP 401)` from the placeholder page). Added
  minimal CORS in `SecurityConfig` (allowed origin `http://localhost:5173`, configurable) with `SecurityConfigTests`;
  `./gradlew test` passes (4 tests). Before the change a preflight was rejected without CORS headers.
- Secret check: no `.env`/`.env.local` file is tracked or would be added; only `backend/.env.example` and
  `frontend/.env.example` (placeholders) will be committed.
- Final Development Environment readiness audit performed. Fixes found by it: Testcontainers now uses `postgres:17`
  (it silently used PostgreSQL 18 via `latest`), and the Gradle test task provides a placeholder `SUPABASE_URL` (tests
  failed on a clean clone without `.env`). Quick Start added to `setup.md`.
- Removed `spring-modulith-starter-jpa` (its `event_publication` entity failed schema validation). Verified afterwards:
  `./gradlew test` passes (`contextLoads()`), and the application starts against the local database.

- Authentication Task 1, Stateless & CSRF Hardening: anonymous requests were getting a `JSESSIONID` cookie (GET through
  the saved-request cache; POST/PUT/PATCH/DELETE through the CSRF token repository). `SecurityConfig` now uses
  `SessionCreationPolicy.STATELESS` and `csrf.disable()` (bearer-only API; both must be revisited if cookie auth or a BFF
  is added). Verified with `./gradlew test` (21 tests pass): `BearerOnlySecurityTests` (MockMvc: valid Bearer passes for
  every method, invalid Bearer gives 401 `invalid_token`, anonymous requests create no session) and
  `AnonymousHttpRequestTests` (random-port real HTTP: `401`, Bearer challenge, no `Set-Cookie`). The new HTTP test was
  seen failing against the old configuration (all methods) and against `STATELESS` alone (all but GET).

- Authentication Task 2, real token verification: added `backend/http/auth.http` (IntelliJ HTTP Client sign-up and
  sign-in against the Supabase Auth REST API, calls the backend with the Bearer token; the sign-in handler logs only
  non-sensitive claim facts) and a git-ignored private environment file with a tracked `.example`. A real access token
  was inspected: `alg=ES256` with `kid`, `iss=<SUPABASE_URL>/auth/v1`, `aud=authenticated`, lifetime 3600 s, and no
  `full_name`/`name` in `user_metadata`. Details are in `setup.md`. No backend code changed.

- Authentication Task 3, audience validation: `application.yaml` now sets `audiences: authenticated`. `JwtValidationTests`
  (real decoder, local JWKS, tokens signed in the test) was seen failing first: tokens with another or no `aud` were
  accepted (404 instead of 401). After the change `./gradlew test` passes (27 tests); valid tokens pass, and wrong or
  missing `aud`, another issuer, expiry, and a wrong signing key give 401.

- Authentication Task 4, REST authentication errors: a missing or invalid token now gets `401` with an
  `application/problem+json` body (`code: UNAUTHENTICATED`) and keeps the `WWW-Authenticate: Bearer` header, via
  `ProblemJsonAuthenticationEntryPoint`. `ProblemJsonErrorTests` failed first (no body, no content type). `./gradlew
  test` passes (29 tests). `FORBIDDEN` (403) and `VALIDATION_ERROR` (400) are deferred to the first features that need
  them (400 with `PATCH /me`); `requestId` is not returned in the MVP. `api.md` §1.2 was updated accordingly.

- Authentication Task 5, `identity` module and profile provisioning: an authenticated request now creates the caller's
  `app_users` row once (`INSERT ... ON CONFLICT DO NOTHING`, own short transaction), named from
  `user_metadata.display_name`, else the email local part, else `Viewer-` plus 6 ID characters. Added `DisplayNames`,
  `UserProfiles`, the public `ProfileProvisioner`, and `ProfileProvisioningFilter` in `config`. Verified with
  `./gradlew test` (52 tests pass): unit tests for the name rule, PostgreSQL tests for the upsert (the concurrency test
  catches a check-then-insert implementation in 5 of 5 runs, versus 1 of 3 before it was repeated for 20 rounds), request
  tests for provisioning (valid token creates, anonymous and invalid token create nothing, a database failure stops the
  request), and `ModularityTests`. Not done: the JPA entity (deferred to `GET /me`), and a check with a real token that
  carries `display_name`.

- Authentication Task 6, `GET /me` and `PATCH /me`: `GET` returns the caller's `id`, `displayName` and `createdAt`;
  `PATCH` renames the caller (200 with the updated profile, `updated_at` set from an injected `Clock`, `created_at`
  unchanged). A bad name (blank, over 80 characters counted as characters, control or invisible characters, missing
  field) or an unreadable body gets 400 `problem+json` with `VALIDATION_ERROR` and leaves the profile unchanged;
  anonymous calls get 401 before the body is read; an `id` in the body is ignored. `identity` now uses the layout
  `application/`, `domain/`, `persistence/`, `web/` (documented in `architecture.md`); the `AppUser` JPA entity matches
  `app_users` under `ddl-auto: validate`. Verified with `./gradlew test` (79 tests pass), including temporary
  deliberate bugs that the tests caught (id taken from the body, `PATCH /me` open to anonymous callers, the old
  session and CSRF configuration). Redundant tests were removed. Not done: a check with a real token end to end.

## Current Task

Movie Catalog & Watch Alone, backend first. Authentication & User Profile is complete on the backend (Tasks 1 to 6);
two parts are deliberately postponed, so its milestone box stays unchecked:

- the React login, register and logout screens (FR-AUTH-04, former Task 8), to be built with the whole frontend;
- one part of the end-to-end check with a real Supabase token: on 2026-11-23, with an existing account, signing in,
  `GET /me` (200, profile created, name from the email because that account has no `display_name`) and the `playback`
  call (200) worked. Still to be checked: a new account whose sign-up carries `data.display_name`, and `PATCH /me`.

The per-endpoint Security rules (former Task 7) are merged into the catalog work, because the first public endpoints
(catalog) and the first authenticated one that is not `/me` (playback) appear there.

Catalog plan (agreed, not started): module `catalog` with the same four-package layout as `identity`; a `MovieProvider`
interface with a `KKPhimProvider` adapter (`phimapi.com`, the only provider, chosen by the user); tests use a local fake
provider server, never the real API. Order: pure rules, adapter against the fake server, provider failures
(`PROVIDER_UNAVAILABLE`, new `MOVIE_NOT_FOUND`), `GET /movies`, `GET /movies/{providerKey}/{movieId}`,
`GET /catalog/home` (`featured` is the 5 newest movies, a derived value), `GET .../playback` (authenticated), access
rules. `episodeId` is the episode slug; playback uses the first provider server that has an `.m3u8` link for it. No
cache in the MVP.

Frontend slice 2c (movie detail page, `/movies/:providerKey/:movieId`) is done: the landscape image as the background with the
poster, title, type and episode count, genre chips that open the filtered list (`genreSlug` maps the name to the filter
slug), the full synopsis, "Xem ngay" to the first episode (`/watch?episode=...`), "Xem cùng" opening the coming-soon dialog,
the episode list (hidden for a single-part movie), a "Phim cùng thể loại" row, the browser tab title, and loading, not found
(404, also for an unknown provider) and error-with-retry states. The watch route is still a placeholder (slice 4). Verified
with `npm run lint`, `npm test` (48 tests), `npm run build`, and in Chrome against the running backend for a series, a
single-part movie and two unknown addresses. The retry state of a provider failure was not provoked.

Frontend slice 3 (login and profile) is implemented, with the real Supabase check still to do by hand: `@supabase/supabase-js`
(lazy client in `shared/lib/supabase.ts`), `apiGetAuth` and `apiPatchAuth` send the Bearer token only for calls that need it
(`GET` and `PATCH /me`; public endpoints never get a token, since the backend answers 401 to a bad one), `features/auth`
with `AuthProvider` (session plus the profile from `GET /me`, with a fallback name from the sign-up metadata or the email),
the login and register dialog (display name, email, password of 6+ characters, terms; an "check your email" step when the
project asks for confirmation; an address that is already registered is detected), the profile dialog (`PATCH /me`) and the
account menu in the header and drawer. Pure helpers are unit tested (62 tests): display-name rule mirroring the backend,
email and password checks, and the Vietnamese messages for Supabase errors. Verified with `npm run lint`, `npm test`,
`npm run build` and in Chrome for the form validation (no request is sent while a field is invalid). Not verified yet: a
real sign-up and sign-in against Supabase, `GET /me` with the real token (including the name from `data.display_name`), and
`PATCH /me`; they are done by hand because the assistant must not create accounts or type passwords on a hosted service.
On 2026-11-26 the user signed in with a real account: the header shows the avatar menu with the name and the email, so the
sign-in and the session work. Still to check by hand: renaming in "Hồ sơ" (`PATCH /me`), the session surviving a page reload,
sign-out, and a new account whose sign-up carries a display name. The Authentication milestone stays open until then. Forgot-password was added on 2026-11-28 (see "Deployment and polish").

Frontend slice 4 (watch page, `/movies/:providerKey/:movieId/watch?episode=...`) is done: a guest only sees the invitation to
sign in or register and `playback` is not called; a signed-in user gets `GET .../playback` (with the token) and the stream
plays in a `<video>` through hls.js (loaded on demand, its own 578 kB chunk; native playback is only the fallback for
browsers without Media Source Extensions); the episode list switches episodes through the `episode` parameter (an unknown
one falls back to the first); states for loading, no source (404), provider failure with retry, and a stream the browser
cannot play with retry. Two findings: recent Chrome (157) answers "maybe" to `canPlayType` for HLS but its native player
stopped after the playlist, so hls.js must be preferred over native playback; and with Vite's dev server the first dynamic
import of hls.js broke when the dependency was re-optimized mid-visit, so `optimizeDeps.include` lists it in
`vite.config.ts`. Verified with `npm run lint`, `npm test` (68 tests), `npm run build`, and in Chrome with the user's
signed-in session against the real provider: the episode loaded (1920x802, 15:22), played and buffered, switching episodes
worked, and an unknown episode fell back to the first. Not checked: the guest view (the session was not signed out), the
no-source and provider-failure retry states, mobile, Safari. The main bundle is about 593 kB (React, Router, Supabase); not
split yet.

Watch page player rework: the browser's own controls are replaced by a custom bar (`features/watch/components/Player.tsx`,
`PlayerControls.tsx`, `hooks/usePlayerState.ts`, `hooks/useHls.ts`): the progress bar (with the buffered range) sits above the buttons,
then play and pause, back and forward 10 seconds (5 until 2026-11-28; also the Left and Right keys), volume and mute (the slider opens when the pointer is on the volume button), previous and next episode buttons
(shown for a series and disabled on the first and last episode, absent for a single movie) and, on the right, playback speed, picture-in-picture (hidden where unsupported) and full
screen; Space or K, M and F are shortcuts, the controls hide after 2.5 s of inactivity while playing, a click on the video
toggles play and a double click toggles full screen. When an episode ends the next one starts. Volume, mute and speed are
remembered (`playerPrefs.ts`); the speed also sets `defaultPlaybackRate`, because loading a stream resets the speed. The
container goes full screen so the controls stay. Browsers without Media Source Extensions (iPhone Safari) keep the native
controls. Not built on purpose: quality choice (every sampled KKPhim stream has a single ~1080p level; the selector should
come from `hls.levels` and show only with more than one level), skip intro (no data), mic, CC and download. Unit tests
cover time formatting, seek clamping, neighbouring episodes and the saved preferences (82 tests). Verified in Chrome with
the signed-in session: play, pause, 5 second seeks, speed menu and its memory across episodes, picture-in-picture in and out,
next episode, automatic switch at the end of an episode, no next button on the last one, and the failure state (episodes 7
and 8 of the sampled series return 404 at the provider). Not verified: full screen (the browser used by the assistant
refused the request, now caught instead of an unhandled error), auto-hide of the controls, touch, Safari, the volume
slider and the guest view.

Home interest cards: each theme card shows the poster of a movie of that theme (one request per theme, `pickDistinct`
makes sure no movie appears twice and prefers one released this year; the API has no popularity data, so it is a recently
updated movie, not a "hot" one), with the bold theme name and "Khám phá" with an arrow; a theme without a cover, or while
the covers load, keeps its flat pastel color. The row has padding on top so a lifted card is no longer clipped. The
home page now makes eight more provider requests (one per theme); if the provider turns out to be slow or rate limited,
cache or reduce them. The previous and next episode buttons of the player are arrows only.

More movie information (done, verified 2026-11-26: backend 189 tests, frontend 102 tests, checked in Chrome with real
data): the API now carries `originalTitle`, `quality`, `language` and `progress` on every movie, and the detail adds
`releaseYear`, `duration`, `views`, `actors`, `directors` and `trailerUrl` (docs/design/api.md §2.2). The home hero first
ranked this year's movies by views read from the detail of each (replaced on 2026-11-27, see below). The UI shows quality, language and "Tập 8/24" / "Hoàn tất 36/36" / "Full" stickers, the
Vietnamese title with the English one smaller, the whole hover popup opens the detail page (pointer cursor), and the popup
plays the muted YouTube trailer when there is one (cropped so YouTube's own controls are hidden), else the backdrop.
The detail page shows year, duration, directors and actors (views are not shown).

Movie tag and card polish (done 2026-11-26, checked in Chrome by the user; `npm run lint`, `npm test` 102 tests, `npm run build`):
the movie type tag ("Phim bộ" / "Phim lẻ") is gone from the hero, detail page, popup and search rows; search rows show the
original title and "year • episode label". The movie card has the quality (FHD or HD) at the top right of the poster, the
episode label at the bottom left, and the year above the title; the language tag is not on cards (it stays in the popup and
detail page, not in the hero). Quality and language are neutral chips (translucent purple-grey with a 1px inner outline); only
the episode tag is colored. The hero opens the detail page on a click (pointer cursor; links and buttons keep their action).
The glass buttons, the popup's secondary buttons and the "Sắp ra mắt" tag have thinner or no borders. The popup trailer keeps
the 144% crop and now fades its top and bottom edges into the popup color to hide YouTube's title and seek thumbnail strip;
YouTube's center pause and previous/next buttons still show (dropping `loop` and `playlist` may remove the arrows, not tried).
Findings: the provider's list endpoints carry no total episode count (only the detail does), so cards show "Tập 2", not
"Tập 2/12", unless the show is finished; hero, popup and detail show the total. Some synopses end with "…" because KKPhim
itself cuts them. KKPhim has Thuyết Minh and Lồng Tiếng versions as separate servers for about 1 in 5 movies, but the
backend picks only the first server, so there is no audio-version choice yet (idea for later, needs an API change).

Several countries in the browse filter (done 2026-11-27; backend `./gradlew test` 200 tests, frontend `npm test` 111 tests,
lint and build pass): `GET /movies` takes up to 5 `country` slugs, comma-separated or repeated, matched with OR (the
provider treats a comma as OR; its genre filter does too, so `genre` stays a single value because AND would need many
provider requests per page). Rules live in `CountryFilter` (blank and repeated values dropped, max 5, lowercase slug with
single hyphens); a breach is 400 `VALIDATION_ERROR`; `docs/design/api.md` is updated. In the UI the country row is
multi-select ("Tất cả" lights only when nothing else is chosen, the rest dim at 5), the title lists the names, each country
has its own "Đang lọc" chip and the filter count counts each country (`countrySelection.ts` holds the pure rules). Checked
with `curl` against the running backend and the real provider (OR result, 400 for 6 slugs and for a bad slug). Not yet
checked by eye in the browser. The filter panel, header menu, search field and buttons also got thinner (1px) or no borders.

Cinema, anime, year, this year's rows and a better hero (done 2026-11-27; backend `./gradlew test` 227 tests, frontend
`npm test` 125 tests, lint and build pass; the ranking was checked on real provider data with a script, and the lists with
`curl` on the running backend): `GET /movies` has `list` (`CINEMA`, `ANIME`: the provider's cinema and animation lists; the
list wins over `type` and search ignores it) and `year` (1900 to 2100, 400 otherwise; it also applies to search). Every list
item now carries `ratingCount` (IMDb vote count, else TMDb, read from the list, so no call per movie): it tells how well
known a movie is, which is a better "hot" signal than the provider's own view count (small, and it needs a detail call per
movie). The hero (`HeroPicks`) is a mix: the 2 best known cinema films, the best known Korean series and the 2 best known
other series (anime included), most rated first; a place nobody can fill goes to the best known movie left. `GET
/catalog/home` also has a `cinema` section ("Phim chiếu rạp"): up to 14 cinema films of this year, the best known first;
both are left out when their list fails, and the home page makes about 4 provider calls instead of about 26. Chinese
series are not given a hero place: their IMDb counts are tiny (Douban is where they are rated), so the data cannot tell
which one is well known. The data is cumulative, so it favours well-known titles over what is trending this week. Years
are never hard coded: movies of this year come first and last year's fill only the missing places, so early in a new year
the hero and the cinema row are not empty; the "Dành cho gia đình" row asks for the current year and tops up from the
previous one (`recentYears.ts`). The menu has "Chiếu rạp" and "Anime" (`/movies?list=...`, no type row in the filter
panel, their own chip and title; add Nhật Bản for Japanese anime); TV Shows stays hidden. The filter panel has a "Năm" row
(the current year and the nine before it, read at run time). Lists keep the provider's order, which is the last update,
not the release year (the provider can sort by year but then a new episode of an older series no longer lifts it, so the
year filter was chosen over a sort option). Known concern: the provider answered HTTP 429 once after many calls in a row;
the home page now makes far fewer calls, so a cache with a few minutes of expiry in the backend (Caffeine behind
`MovieProvider`, not for `playback`) is still worth doing but less urgent. Not checked by eye in the browser yet: the "Năm"
row, the cinema and anime pages, the new hero (the running backend must be restarted to serve it). (Since 2026-12-13 the home rows'
"Xem tất cả" links do carry the current year.)

Frontend reorganisation (done 2026-11-27, files only moved, no behaviour change; `npm run lint`, `npm test` 127 tests, `npm run
build` pass): `catalog`, `watch`, `auth` and `party` now have `api/`, `components/`, `hooks/`, `lib/` (pure rules with their
tests; in `catalog` grouped as `browse/`, `movie/`, `home/`), `pages/` and, for auth, `context/`; the shell is in
`app/layout/`. The single stylesheets were split into one `.css` per component or page next to it, and each feature's
aggregator (`catalog.css`, `watch.css`, `auth.css`, `party.css`, `app/layout/layout.css`) imports them in the original
order; the built CSS has exactly the same rules as before except the unused `.type-badge`, and no rule that could change
the look moved after another one it competes with (checked on the built bundles). The convention is in
`docs/architecture/conventions.md`. Known smell for later: `EpisodeList.css` and `Hero.css` styles are also used by the
watch page and the detail page across features; they should become shared components.

Slice 5 (done): `/together` is a "Sắp ra mắt" page with sample rooms built from real posters, labelled "Dữ liệu minh họa";
every action opens the shared Soon dialog. Rooms and the Watch Party engine are still not built.

UI polish (done 2026-11-27, `npm run lint`, `npm test` 127 tests and `npm run build` pass): the language tag shows only
Vietsub (Thuyết Minh and Lồng Tiếng are never shown, and no audio-version choice is planned); header and movie title text
is larger and the header spacing tighter; "Khám phá tất cả" has an arrow; the footer is a centered block (logo, slogan, one
sentence about watching with friends and people who love films, copyright), with no social icons or link row because the
project has none yet. Checked by eye by the user while working; the cases below were not.

Deployment preparation (2026-11-27, `./gradlew test` 229 tests): `backend/Dockerfile` (two stages, JRE 21, runnable jar only,
`-XX:MaxRAMPercentage=70`) and `.dockerignore`; the port comes from `PORT` (`server.port: ${PORT:8080}`); `GET /actuator/health`
is public and shows only the status (`HealthEndpointAccessTests`; every other actuator endpoint needs a token and only `health`
is exposed); `frontend/vercel.json` sends every path to `index.html`. The image was built and run locally against the local
database (health `UP`, home 200). Plan: frontend on Vercel (root `frontend`, `VITE_SUPABASE_URL`, `VITE_SUPABASE_PUBLISHABLE_KEY`,
`VITE_API_BASE_URL` ending in `/api/v1`), backend on Render (Docker, root `backend`, health check `/actuator/health`, Singapore),
database on the existing Supabase project through the Session pooler (port 5432, never the Transaction pooler) with the Supabase
Data API switched off, because Flyway creates the tables in `public`; `DB_URL` is the JDBC form, and
`SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=5`. `CORS_ALLOWED_ORIGINS` must be set to the Vercel address, and the Vercel address
added to Supabase Authentication (Site URL and Redirect URLs). All of this was done on 2026-11-27 and 28 (see "Deployment and polish").
Optional hardening not done: a `V2`
migration that enables row level security on every table. The free Render web service sleeps when idle, and the free
Render database expires after 30 days, which is why Supabase is used for the database.

Deployment and polish (2026-11-27 and 28; `./gradlew test` 231 tests, `npm test` 149 tests, build and lint clean). The frontend
runs on Vercel (`https://filmtogether.vercel.app`, root `frontend`, the three `VITE_*` variables as Config), the backend on
Render (`https://cinetogether-h99g.onrender.com`, Docker, free plan, health check `/actuator/health`) and the database on
Supabase through the Session pooler. Render's shared build address was rate limited by Maven Central (HTTP 429) and retrying
alone did not help, so the image build reads dependencies through a mirror first (`backend/docker/mirror.init.gradle`, copied by
the Dockerfile and used only there) and still retries the Gradle step. UptimeRobot probes the health endpoint every 5 minutes to
keep the free instance awake; it sends HEAD requests, which were rejected with 401, so `/actuator/health` now allows HEAD too
(`HealthEndpointAccessTests`, written first and seen failing). The home page, a movie page, sign-in and playback work on the
deployed site (seen by the user).

Frontend changes of 2026-11-28: sign-up asks for the password twice (`validatePasswordConfirmation`), and the login dialog has
"Quên mật khẩu?": `resetPasswordForEmail` sends a link, and when the user comes back through it Supabase raises
`PASSWORD_RECOVERY`, which opens a dialog for the new password (`AuthProvider`, `AuthDialog`); the Vercel address must be in the
Supabase Redirect URLs, and the flow was not tried end to end with a real email. The full screen button no longer fails silently on
iPhone Safari: `fullscreenMethod` puts the container on screen where the browser can and the `<video>` itself otherwise, so on an
iPhone full screen is Apple's own player (without our controls and with its own 10 s skip). The skip step is 10 seconds. On a
touch screen two taps on the left or right third of the video skip back or ahead (`tapGesture`, `useVideoTaps`; a single tap
plays or pauses after 280 ms; two taps in the middle do nothing yet; the mouse keeps click and double click). The header sign-up
button is hidden on phones (the drawer has both actions), the search box of the movie page turns the browser's autocomplete off,
and the pagination buttons are arrows only. Measured on a live stream: KKPhim serves one 1920x800 level at about 3.5 Mbps and
about 24 to 25 frames per second, with no dropped frames and about 140 s buffered, so the slight judder on a 60 Hz screen comes
from the source. KKPhim has no intro markers, no cast photos and no search by actor name; its search ignores accents and matches
titles only.

Watch Party room screen mock (done 2026-12-01, `/rooms/:roomId`, outside the site layout; `npm run lint`, `npm test` 155
tests and `npm run build` pass; looked at in Chrome on a wide screen only): UI with sample data in `features/party`, no
backend and no WebSocket. Figma credits ran out, so this mock in code is the visual reference for the room. Contents: compact
one-line header (name, PRIVATE/PUBLIC, online count, invite popover with copy, leave), the player picture (a sync pill only
while out of sync), one bar under it (poster, "Đang chiếu" title, Host-only "Đổi phim", own microphone and camera; no speaker
button, the movie volume stays in the player), camera tiles (the tile area scrolls on its own; no pin button, rooms hold 6 to 8), a side panel with Chat and People tabs (Meet style chat), the
Host-only "Đổi phim" dialog (search, pick, episodes, confirmation for the whole room) and the Host leave dialog of FR-ROOM-07.
In development a small bar switches role, state (loading, syncing, reconnecting, full, ended) and empty chat; the same values
work as `?role=viewer&state=full&chat=empty`. Decisions: camera and microphone were kept at the user's request although
`CLAUDE.md` lists voice and camera as out of scope; they are drawn only, with no WebRTC, no API field and no backend, and the
scope decision must be settled before any real work on them. Only the Host can play, pause and seek (`PLAYBACK_COMMAND` is
Host-only); a viewer sees "Host đang điều khiển". No "my rooms" list: rooms live at most 4 hours, history is out of the MVP,
and a lapsed member needs the invitation again. Not checked: the phone and tablet layouts (the bottom sheet and the tile strip)
and the full-room and ended states by eye.

Watch Party plan (agreed 2026-12-01): the full phase-by-phase checklist is `docs/development/watch-party-plan.md`. Decisions:
one `watchparty` module (chat inside it); camera and microphone will be built for real as the last phase (WebRTC mesh, signalling
over the room WebSocket, STUN/TURN), which changes the scope, so `requirements.md` §7, `api.md` §3 and `CLAUDE.md` are to be
updated, with the user's approval, when that phase starts; an in-memory counter for the public endpoints' rate limit; a 5 second
sweeper for deadlines; a 1.5 second drift threshold to start with, tuned by testing; `catalog` exposes a small public check for a
movie and episode. Next: phase 0 and step 1.1 (pure rules, test first). Nothing of the plan is implemented yet.

Watch Party backend (2026-12-01 to 2026-12-11; `./gradlew test` 803 tests pass; the live checklist with a commit per step is
`docs/development/watch-party-plan.md`): phase 1 (Room Management, steps 1.1 to 1.10) is done in the backend; steps 1.8 to 1.10 are not committed yet and nothing is pushed.
Module `watchparty` (`domain/{room,membership,playback}`, `application`, `persistence`, `infrastructure`, `web`). Pure rules:
`MembershipRules`, `HostSuccession`, `RoomPolicy` (limits and the capacity of 6), `InviteCodes`, `RoomNormalization`, `RoomCapacity`,
`EmptyRoomClock`. `POST /api/v1/rooms` (create) and `POST /api/v1/rooms/join` (by invitation code) and `GET /api/v1/rooms/{roomId}` (the room snapshot) `POST /api/v1/rooms/{roomId}/leave`, `POST .../transfer-host`, `POST .../members/{membershipId}/kick` and `POST .../end` work. The frame for every change to an
existing room is `RoomOperations.run(roomId, action)`: one short transaction that locks the room row, then answers `NotFound`, `Ended`
(a room past a deadline is saved as ENDED and refused, as a returned value so the saving is not rolled back) or `Done`, after
bringing the members and the Host up to date with the clock, running the action (`Rooms.join`, `Rooms.snapshot` and `Rooms.leave`), and
updating `empty_since`. Join is proven under concurrency (eight users, one last slot; ten rounds; the room lock removed on
purpose makes the tests fail). Request fields are validated with `@Valid` and `@NotBlank` in `web/`, business rules stay in `domain/`
(`docs/architecture/conventions.md`). The snapshot runs in that frame too (so the Host and the seats are up to date); only a member who holds a seat may read it, every
other user gets 403 `MEMBERSHIP_REQUIRED`, and the display names come from `identity.DisplayNameLookup`. Leave follows watch-party.md §5.2: the pure rule `LeaveRules` picks case A (a connected member takes over), B (the room awaits a Host)
or C (the room ends with `LAST_MEMBER_LEFT`, answered as a 200 `ROOM_ENDED`); a user without a seat gets 403. Host and the last member
leaving at once, and one user leaving several times at once, are proven with the room lock (removing it makes the tests fail).
The three Host-only operations (transfer, kick, end) share one gate, `HostAuthority`
(only the Host while `CONNECTED`; a stranger gets 403 `MEMBERSHIP_REQUIRED`, any other member or a reserved Host gets 403 `HOST_ONLY`), which runs
under the room lock before the target is looked at; the target membership id is looked up among the members of that room only (else 400
`INVALID_TARGET`, a code added to `api.md` with the user's approval). Two transfers at once commit one, and a transfer racing a kick of the same
member never leaves a removed Host (the room lock removed on purpose makes both tests fail). `RoomAccessRulesTests` pins the security rules
of `/rooms/**`. Because no WebSocket exists yet, no user is `CONNECTED` in real use (a REST Join only reserves a seat), so the Host-only
endpoints work end to end only after phase 3; the tests insert `CONNECTED` rows with SQL. Not done in phase 1: closing the socket of a removed
or replaced member and the `ROOM_CHANGED`, `ROOM_ENDED`, `MEMBER_KICKED` events (3.7), and a manual check with a real Supabase token. Phase 2 (public rooms) has started: joining a PUBLIC room by `roomId` (2.1) works
(`Rooms.joinPublic`; a PRIVATE room is answered exactly like an unknown id). The public preview (`GET /api/v1/public-rooms/{roomId}`) and list (`GET /api/v1/public-rooms`) work without a token
(2.2 to 2.4): read only (no lock; a room past a deadline is reported gone or left out of the list, never saved as ENDED here), answered from a
whitelist DTO, with leak tests that look for sentinel values in the raw JSON. The deadline rule lives twice, in `RoomPolicy` (preview) and in the SQL of
the list (needed for paging); `PublicRoomsTests.aListedRoomIsDescribedAsInThePreview` and the list tests keep them in step. The two public endpoints are rate limited (2.5): 60 requests per minute per client address, one count for both
(`FixedWindowRateLimiter`, in memory, one instance; `429 RATE_LIMITED` with `Retry-After`; settings `app.rate-limit.public-rooms.*`). The tests set the limit far out of reach in
`build.gradle.kts` and `PublicRoomsRateLimitTests` sets its own. Behind Render's proxy every client may look like the proxy's address until forwarded headers are trusted: to be
checked on the deployed service (plan 6.3a). Phase 2 backend (2.1 to 2.5, 2.7) is done and was checked by hand on a real server over HTTP with a throwaway PostgreSQL (2026-12-10): the
list and the preview answer as designed, a PRIVATE room answers like an unknown id, an ended room is 410, no invitation code, user id or private name appears, 60 requests
pass and the next ones get 429 with `Retry-After`, and a protected endpoint is not limited. Not done: 2.6 (the `/together` page wired to the real API; proposed to move into phase 5 so
the page is wired once, together with the WebSocket, decided on 2026-12-10: moved to phase 5, because with no WebSocket nobody is CONNECTED and a room leaves the list 30 seconds after it is created) and 6.3a (check the rate limit behind Render's proxy), so the "Public Room Discovery & Preview"
milestone below stays unticked. Phase 3 (WebSocket and synchronized playback, backend) is done (2026-12-11). The room socket is `/ws/rooms/{roomId}` (origins limited to
`app.cors.allowed-origins`, no token in the handshake). The first message must be `AUTH`: the token is checked with the same `JwtDecoder` as the API and, under the room lock
(`RoomOperations.run` with `Rooms.attach` as the action), the member becomes CONNECTED through a new `connection_id` (the first to attach to a room awaiting a Host becomes
the Host; a second device replaces the first, which gets `SESSION_REPLACED`). A close only releases the member if it is still their current connection, so the late close of a
replaced one changes nothing. The Host's `PLAYBACK_COMMAND` (`SELECT`, `PLAY`, `PAUSE`, `SEEK`) is checked under the lock (connected Host, over the current connection) and ruled by the
pure `PlaybackRules` (`expectedVersion`, one version per accepted command). What happened is told only after the commit: `Rooms` and the frame publish `RoomEvent`s and `ws` listens
(`RoomEventBroadcaster`), so the application knows nothing of WebSocket; kick, leave, end and transfer of phase 1 now close or notify the sockets. `ConnectionWatchdog` closes
connections that never authenticate, whose token ran out, or that are silent, and pings the rest; a connection may send 60 messages per 10 seconds. `StartupRecovery` (moved up
from 4.4) turns every CONNECTED member into a reservation before the first socket is accepted. Not done: the frontend. The sweeper (4.3), which was the reason not to deploy phase 3 without it, is now done (see phase 4 below). Not checked by
hand: a successful `AUTH` with a real Supabase token (the tests use a fake `JwtDecoder`). Known limits: events are sent in the publishing thread, so a REST kick, end or leave can wait up to the 5 s send limit for each slow socket; two paths have no test of their own
(detaching when the socket closed during `attach`, and the events that may reach a connection before its snapshot, which `version` makes harmless). The socket error codes `TOKEN_EXPIRED`, `UNKNOWN_MESSAGE_TYPE`, `NOT_SUPPORTED`, `INTERNAL_ERROR` and `SESSION_REPLACED`, accepting a handshake that sends no `Origin`, and the close-code scheme (`api.md` §3.4 and §3.5) were approved by the user on 2026-12-11. Phase 4 (chat, sweeper, cleanup) is done (2026-12-11). Phase 5 (the frontend wired to the real backend) is done except the checks that need two accounts. Next: those checks, then phase 6 (integration tests and deployment). Not done: camera and microphone (last phase). Open items kept in this file: the Render health check restart, scheduled rooms, room name and
capacity for later.

Phase 4 (chat and connection recovery, backend; 2026-12-11; `./gradlew test` 803 tests pass, 97 of them new): **the sweeper** (`RoomSweeper`, every 5 seconds, settings
`app.watch-party.sweeper.*`) is a polling job: a read-only query (`RoomSweepQueries`, ACTIVE rooms only, one UNION branch per deadline) names the rooms that are probably due, and each is run
through `RoomOperations.run`, which locks it and looks again; so a stale guess (the member reconnected a moment ago) changes nothing, a room ends once, and people who only watch now hear
`HOST_CHANGED`, `ROOM_CHANGED` and `ROOM_ENDED`. Each room has its own transaction and a failing room does not stop the others; the scheduler has two threads so a slow broadcast cannot stall the
connection watchdog. The background jobs are switched off in tests (`build.gradle.kts`) and tests call them directly. **Chat:** `CHAT_SEND` (`RoomChat.send`, in the room frame) accepts plain text
(`ChatContent`: trimmed, not blank, at most 1000 characters counted as characters, no control characters except a line break, no NUL) from a CONNECTED member over their current connection, stores it, and
tells the whole room `CHAT_MESSAGE` after the commit (the sender gets `COMMAND_ACK {messageId}`); `GET /rooms/{roomId}/messages?limit=` (`RoomChat.recent`) returns the latest 50 at most, oldest first, to any
seat holder (a returning member reads before connecting); a limit outside 1 to 50 is 400, a room that ended or ran out of time is 410. `ChatCleanup` deletes the chat of ENDED rooms every hour (no lock needed: nothing is
stored once a room has ended). The contract changes (the `{messageId}` acknowledgement, `limit` validation, control characters, removing `NOT_SUPPORTED`) were approved by the user on 2026-12-11 and are in `api.md`. A flaky
older test (`aCommandWithAnExpiredTokenIsRefused`) was made to accept either order. Mutation checks: dropping the `ACTIVE` filter of the sweep query, the room filter of the history query, the `ENDED` filter of the cleanup, and the
room lock each turned tests red (4 of the 6 new race tests notice the lock removal). Not checked by hand: the sweeper running on a real server for minutes, and a successful `AUTH` with a real Supabase token. Milestone "Realtime Chat &
Connection Recovery" stays unticked: the chat screen and the browser side belong to phase 5. Known limit: with two backend instances overlapping during a deploy both sweep; the room lock keeps that harmless.

Phase 5 (the frontend wired to the real backend; 2026-12-11; frontend `npm run lint`, `npm test` 228 tests and `npm run build` pass): the room screen, `/together`, creating and joining a room
now use the real API and the room WebSocket, with no sample data left in `features/party`. `RoomSocketClient` (plain TypeScript, tested with a fake socket and fake timers) owns the connection:
`AUTH`, a fresh token sent every 5 minutes on the open socket, command acknowledgements, reconnecting with a growing delay, and stopping for good when the member is removed, replaced or the room ends;
`useRoomSession` adds the room reducer, the chat history and a queue so Host commands are sent one at a time against the right version. The player of Watch Alone takes an optional `RoomControl`:
the Host's controls move the video at once and are sent to the room (a drag on the progress bar sends only its last position), a viewer's play, pause and seek are disabled, and `useRoomSync` keeps every
video within 1.5 seconds of the room's position (0.4 s right after a command; no seeking while the video is buffering; a click is asked for when the browser blocks autoplay). Rooms can be created from
`/together`, the home strip and every "Xem cùng" button (the movie is carried in `?newRoom=provider~movie`); `/join/:inviteCode` signs the visitor in first and then joins; a member whose seat ran out can
rejoin with the invitation code kept in the tab. A 15 minute warning shows before the room closes. Camera and microphone are hidden until phase 7. `AuthProvider` now sits above both layouts (`AuthRoot`).
Checked by hand with one real account against the real backend and database: create (public, with a movie), connect, play (version 1), seek (version 2, stored position matched), chat (stored), reload
(back at the right position, chat history restored), the room in the public list and its preview, the Host leave dialog and ending the room (`ENDED`, `HOST_ENDED`). **Not checked** (these need two
accounts and two windows): two people in one room, the viewer lock, sync between two browsers, transfer, kick and its notice, a replaced session, losing and regaining the network, a room that expires,
the autoplay-blocked overlay, phone and tablet layouts, Safari. The Public Room Discovery, WebSocket and Chat milestones stay unticked until those are done (phase 6.4).

Pause when nobody holds the remote (2026-12-12; backend `./gradlew test` 814 pass, frontend 229 pass; decided with the user after two-window tests showed a
Host who reloaded lagging behind a room that kept running): a running playback now stops where it had got to (a system PAUSE, version + 1, `PLAYBACK_UPDATED`
sent) when the current connection of the Host is lost, when the Host leaves and nobody connected can take over, and at startup recovery; a Host who hands the
room over by leaving, a member who is not the Host, a replaced connection and the late close of an old one change nothing (`RoomsHostGonePauseTests`, a socket
test, a race test of a reloading Host, `StartupRecoveryTests`; removing the Host check turned a test red). Viewers see a banner "Host đang kết nối lại".
`watch-party.md` §6.2 and `api.md` §3.3 are updated. Frontend sync findings from the same tests (real log lines, `[room-sync]` in the dev console): an
autoplay-blocked page after a reload (`blocked: true`) is now played muted with a "Bật tiếng" button (not saved as the viewer's volume), a video stuck waiting
for data for 4 s is moved to the room's position, the drift threshold is 1 s (0.4 s for 4 s after a command, joining or the click), nothing seeks while a
click is awaited, and the overlay shows only while the room plays. Not checked by hand yet: the pause on Host disconnect with two real windows, the muted autoplay
path (this browser never blocks), and the stuck-video rescue.

Room screen polish and responsive check (2026-12-11 and 12; frontend `npm test` 229, lint clean, build passes): the header has a round chat tool (lit while the panel is open, with an unread
count when it is hidden) and the side panel slides in and out; the player bar is as wide as the picture and, for a series, has `‹ Tập ›` with a list of episodes (the Host sends SELECT); creating a room and
changing the movie use one search picker (a short list of "Vừa cập nhật" when empty, results while typing); the Host leave dialog says what really happens (alone: the room ends; others connected: they take over;
only reserved: the room awaits a Host) and picks the next Host by avatar, name and "Chuyển"; chat bubbles put my messages on the right. Autoplay: a reloaded page that the browser will not play with sound is played
muted with a "Bật tiếng" button (not saved as the volume), a video stuck waiting for data for 4 s is moved to the room's position, and the drift threshold is 1 s (0.4 s for 4 s after a command, joining or the click). The sync
diagnostics are off by default (`localStorage.setItem('debug-room-sync', '1')` and reload to see `[room-sync]` lines). Layout was checked in frames of an iPhone, an iPhone SE, an iPhone on its side, an iPad in both
orientations, 1366, 1920 and 2560 wide, and a 320 px phone; fixed: the player buttons overflowing a phone, the video taller than a phone held sideways, the 360 px minimum width (now 320). Not checked: real devices, touch,
Safari, the on-screen keyboard, a TV remote, and a layout made for very large screens (the sizes are fixed in pixels). Still not checked by hand: two real people in one room for transfer, kick, a replaced session, losing the
network, and a room that expires.

Phase 6, first part (2026-12-13; backend `./gradlew test` 830 pass; `./gradlew loadTest` has its own results, see `setup.md`): the decisions were to keep Render, Vercel and Supabase,
and to use neither k6 nor Playwright (the load tests are Java, the picture is checked by hand). **6.1** `WatchPartyJourneyTests` (4): create, join by id and by invitation code, connect, play and seek,
a viewer refused, chat and its history, kick, Host leaves and the connected member takes over, end; the Host's connection lost (the room pauses, the Host returns and plays again), a member
reconnecting within the reservation, a second device; stable 10 of 10, and three deliberate bugs turned it red. **6.2** a load environment in `src/test/.../load` (the real application as its own process
with a 384 MB heap, 2 processors and a pool of 5, a PostgreSQL container, tokens made by a test-only decoder) with five measurements: 300 people for the last seat (one winner, no 5xx; the room lock removed
turns it red), 10 up to 160 rooms of six (960 sockets: no failure, no lost message, update to a viewer p95 under 21 ms, max 80 ms; no breaking point on this machine), a member who stops reading (dropped
after 25 s, nobody else delayed), the server killed with 30 rooms playing (all 180 sockets back in 3.7 s after it was healthy, nobody lost a seat, every room paused), and a slow or silent movie provider
(the database pool is not used up) and a frozen database. **6.3b** (code) `/actuator/health/liveness` is public and does not look at the database, and Hikari fails after 5 seconds (it was 30) and renews
connections every 5 minutes; with the database frozen 45 s the liveness check answers 200 and requests fail after 5.1 s. **6.3a** (code) `server.forward-headers-strategy: native`, so the rate limit
counts the client named by the proxy and a spoofed header does not help (`ClientAddressBehindProxyTests`; `framework` turned it red). Findings: with the database gone for more than 5 s a request used to end as
500; with the user's approval it is now 503 `SERVICE_UNAVAILABLE` (`api.md` §1.2; the error happened inside `ProfileProvisioningFilter`, before any controller, so the filter answers it itself; tests
`DatabaseUnavailableErrorTests` and `ProfileProvisioningTests`; measured again with the database frozen: 20 of 20 requests answered 503 after 5 s); the numbers are an upper bound, since Render's real CPU share is far smaller than this machine's.
Render turned out to sit behind Cloudflare: the connection came from changing Cloudflare addresses and the web server ignored X-Forwarded-For, so the rate limit never applied (65 calls, all 200); the Cloudflare ranges are now trusted proxies (`server.tomcat.remoteip.internal-proxies`, `ProxyTrustSettingsTests`) and the check on the deployed site is to be repeated. Still to do by the user: the Render health check setting (`/actuator/health/liveness`), push and deploy, 6.3a on the deployed site (two networks, a forged header; if Render's proxy is outside the private
ranges set `server.tomcat.remoteip.internal-proxies`), `AUTH` with a real token, a room kept open longer than an hour (token renewal), the two-person checks (6.2g) and 6.4.

Continue watching (FR-MOV-06, added 2026-12-13 at the user's request; scope change approved: `requirements.md` §7, `api.md` §2.5, `database.md` §3.6 and `architecture.md` updated; backend
`./gradlew test` 865 pass, frontend `npm test` 244, lint and build clean). Backend: module `watchprogress` (`domain/ application/ persistence/ web/`), migration `V2__watch_progress.sql` (one row per
user and movie holding the last episode, the position, and the title, original title, poster and episode label so the list needs no provider call; applied to the local database). Endpoints
`PUT`, `GET` (list), `GET` (one movie), `DELETE` under `/api/v1/me/watch-progress` (the user is always the token's subject). Rules in `ProgressRules` and `ProgressInput`: under 30 seconds is not saved, 95 %
or more removes the entry (watched), the position may be at most 5 s past the end, https poster only, at most 50 movies per user; the save is one `INSERT ... ON CONFLICT DO UPDATE`
(12 saves at once, 10 rounds: one row, none fails). Tests: `ProgressRulesTests` (11), `ProgressRowsTests` (9), `WatchProgressEndpointTests` (12); the user scoping of delete, list, find and the pruning
each turned a test red when removed. Frontend: feature `progress` (API client, `useSaveProgress`, `useSavedProgress`, pure `progressMath` with 12 tests); the player saves every 10 s while playing,
on pause and end, and when the page is hidden (`fetch` with `keepalive`), keeping the last position from the video's events because the stream is detached before the cleanup runs; opening a movie
resumes at the saved place (`startPosition` of hls.js) and a movie opened with no episode goes on with the saved episode (`pickEpisode`, 3 new tests); the home page has the row "Xem tiếp của bạn" (progress
bar, "Tập 2 · 3m / 25m", a cross to remove) and the detail page says "Xem tiếp" with the episode. Not recorded in a Watch Party room. Known limits: a finished episode leaves the list (the next
episode of a series is not suggested); the save of the closing page is best effort (the token is read first), so at most the last 10 seconds can be lost; a user can call the save as often as they like
(no rate limit on the REST write). Checked in Chrome with the user's signed-in session on the local servers (2026-12-13): the user watched an episode, the home page listed it, and opening it resumed at the saved place; the card first rounded to minutes (4:45 showed as 5m) and now shows `4:45 / 24:36` like the player (`clockLabel`); the "Xem cùng" button of the watch page was still the coming-soon one and now opens the room creation with the movie (`togetherPath`). The home page strip "Xem phim cùng bạn bè" (`WatchTogetherStrip`) was removed at the user's request (the "Xem chung" menu and the "Xem cùng" buttons remain the ways in). **Not checked yet:** the cross that removes an entry, a movie watched to its end leaving the list, a phone, and a page closed or discarded by the browser; the first deploy applies `V2` to the Supabase database.

Home row "Dành cho gia đình" (2026-12-13; frontend `npm test` 252, lint and build clean; checked in Chrome on real data): the provider lists a genre by last update, so five seasons of one show
(Phòng Thí Nghiệm Crunch) sat side by side and well-known family films were far down (Super Mario 41st, Toy Story 5 36th of 79 this year). The row now reads the 50 movies of the year, keeps one entry per show
(`seasonlessTitle` cuts "(Phần N)", "(Mùa N)", "(Season N)"), puts the most rated first (movies nobody rated go last, not out) and takes 14, with last year's filling a short list (`lib/home/familyPicks.ts`, 9 tests;
it replaced `recentYears.ts`). Other rows are unchanged: "Phim mới cập nhật" and the movie and series rows are by last update with no year filter; the cinema row is this year's, most rated first (backend); the hero
is picked by the number of ratings (IMDb, else TMDb, read from the provider's own list data, no call to TMDb), a measure of how well known a movie is, not of how good. The home row "Phim mới cập nhật" was removed (2026-12-13, the user's choice): 12 of its 14 movies were already in the movie and series rows below it, and the 2 others were animation, which the "Anime" menu covers (measured on the provider's data); the home call still serves the hero and the cinema row. The browse pages ("Xem tất cả", the menu) list by last update, not by release year, so older films appear among this year's when they were updated (24 "Phim lẻ": 18 from 2026, the rest 1994, 2007, 2022, 2024, 2025); the provider can sort by year (`sort_field=year`), but there is no sort option in the API yet. Sinh Tử showed "Tập 8" and "Hoàn tất 8/80": the provider's `episode_current` said "Tập 08" while its latest episode is "Tập 80" (the show is from 2019, not a new season; the provider edited it on 2026-12-12, which put it among the updates, and its list has no "Tập 41"). The progress mapping now trusts the highest episode number of `last_episodes` (list) or of the detail's episodes when the label is a bare number and that is higher (`KKPhimMapping.progress`, 8 mapping and 2 provider tests; fractions, "Full", numbers past the planned total, above 1000 or unreadable are ignored); on 194 real labels from the provider only 2 changed (Sinh Tử 8 to 80, Chitose Trong Chai Ramune 20 to 21). Backend `./gradlew test` 875 pass. Decision (2026-12-13, the user's): the lists keep the provider's order (last update) and no rule guesses which updates are "real"; the filter of the year is how a user leaves out older movies, so every "Xem tất cả" link of the home page (movies, series, cinema, family) now opens the list of the current year (`browseHref` with `year`, read at run time; checked in Chrome: "Phim lẻ · 2026", 24 of 24 from 2026). The heading of the browse page now only names the page ("Phim lẻ", "Phim chiếu rạp", else the genre, else the countries; the other filters are the chips under it): it was "Phim lẻ · Bí Ẩn · Ba Lan, Philippines, Pháp, Quốc Gia Khác · 2023" (`browseTitle`, tests updated, checked in Chrome). The "Phim mới" item of the header menu is still there. Idea not done: remove a show that appears in two adjacent rows.

The most watched, watch time and streaks (FR-MOV-07 and FR-MOV-08, added 2026-12-13 at the user's request; requirements, `api.md` §2.6, `database.md` §3.7 and `architecture.md` updated;
backend `./gradlew test` 924 pass, frontend `npm test` 266, lint and build clean). Decisions with the user: the most watched is the total of different people who saw a movie (one person is one eye for ever;
no 7 day window, every movie with at least one person is listed, `last_viewed_at` is kept so a period can be asked later); watch time is the time the video really plays (the player counts from the events of the video,
so seeking adds nothing), in real time (not scaled by the speed); a day counts for the streak at 60 seconds and is a day of `Asia/Ho_Chi_Minh` (`app.viewing.zone`); `GET /me/watch-stats` exists with no screen.
Backend: module `viewing`, migration `V3__viewing.sql` (`movie_views`, `user_watch_days` the raw seconds per day, `user_watch_stats` worked out in advance and also the lock of a user); `POST /me/viewing`,
`GET /me/watch-stats`, public `GET /trending`. Rules: at most 30 credited seconds per report and no more than the time since the user's last report plus 2 seconds, 24 hours per day, a view at 30 seconds of play in one
viewing, the streak grows the moment a day first reaches a minute, and the current streak is worked out as of today (0 after a missed day). Tests: `WatchTimeRulesTests`, `StreakRulesTests`, `ViewingInputTests`,
`ViewingTests` (a real PostgreSQL, 10 rounds of concurrent beats), `ViewingEndpointTests` (a leak test: the list never says who watched); removing the row lock, the time limit, the zone or the "first minute" rule turned a test red.
Frontend: feature `viewing` (`playClock`, a pure clock with 11 tests, `useViewing`, the API) reports every 10 s while the video plays, on pause and when the page is hidden; the home page has "Phim Đang Thịnh Hành"
(the eye is the number of people) after "Xem tiếp". Checked in Chrome with the user's session on the local stack: 46 s played were recorded as 46 s, after a 850 s seek and 24 s more the day held 86 s (the seek was
not counted), the streak was 1, `movie_views` had the movie and the row showed it with one eye. Fix after the first look (same day): the most watched row showed no year and its card did not lift or open the preview like the others, so the list now keeps the year and the type (migration `V4`, sent with the report) and the row uses the same `MovieCard` as every other row (hover popup, year, original title), and `.row-scroller` has room above so a lifted card no longer loses its top border (this also fixed the "Xem tiếp" cards). Not recorded: time in a Watch Party room; the figure is the player's own, so it is only a personal statistic (the server limits it
but cannot prove it); the first deploy applies `V3` and `V4` to the Supabase database.

Phase 7, camera and microphone (2026-12-13, scope change approved by the user; backend `./gradlew test` 953 pass, frontend `npm test` 272, lint and build clean; the steps are in
`watch-party-plan.md`). Decision: LiveKit Cloud (an SFU, EU Frankfurt project) instead of a WebRTC mesh: one upload per person, TURN included, no signalling of our own. The user created the
project and put `LIVEKIT_URL`, `LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET` in `backend/.env` (an admin call with those keys answered 200 from the real server). Backend: `POST /api/v1/rooms/{roomId}/media-token`
(`RoomMedia` in the room frame; a member connected to an active room gets `{url, token}`, else 403/404/410, 503 `MEDIA_UNAVAILABLE` when not set up); `LiveKitMediaProvider` signs the token locally (2 minutes, one room,
`camera` and `microphone` only, no data); `MediaCleanup` asks LiveKit to remove a person who left or was kicked and to close the call of an ended room (after the commit, own thread). Contract in `api.md` §2.3 I,
`requirements.md` FR-MEDIA-01 to 04. Tests: provider (claims, signature, expiry, admin calls against a local fake server), who gets a token, the endpoint, the cleanup (unit and wired through real kick, leave and end);
breaking the seat check, the removal on kick, or allowing screen share each turned tests red, and a test caught that the SDK counts `ttl` in milliseconds. Frontend: `useRoomMedia` (joins the call when the room opens, turns
nothing on, `livekit-client` in its own lazy chunk of 613 kB), mic and camera buttons in the now-playing bar, camera video, muted mark and speaking ring on the tiles, an "enable sound" banner when the browser blocks audio,
Vietnamese messages for denied or missing devices (`mediaErrors`, 6 tests). **Not checked:** anything with real devices (two or three browsers, other networks, phones), the deployed site (the three `LIVEKIT_*` variables must be set on
Render first), the free plan's limits. Known limits (the first one was fixed on 2026-12-14, see the audit fixes below): a member whose reservation only lapsed was not removed from a running call until they disconnected or the room ended; a kicked person's old token works for up to 2 minutes; no
device picker. Not recorded: media in the viewing statistics.

No speed in a room (2026-12-14, frontend `npm test` 272, lint and build clean): the speed button is gone from the player in a Watch Party room, for the Host and the viewers alike, and the video always plays at 1x there
(`usePlayerState(…, inRoom)`, `PlayerControls inRoom`). The room's position runs at 1x for everybody, so a video at another speed drifted from it and was pulled back every second; the speed saved for Watch Alone is neither used
nor overwritten in a room. Not checked by eye yet. Sync check of the same day: the `[room-sync]` log of two real windows (12 commands) showed drift of at most 0.2 s on every command and no seek, so the "viewer a second or two behind"
seen earlier was not reproduced; it may have come from the Firefox window (its WebRTC kept failing ICE and hopping between LiveKit regions). If it comes back, test two Chrome windows for a few minutes with `debug-room-sync` on.

Audit fixes (2026-12-14, after an audit by an Opus agent of all the Watch Party cases; its full list of findings and the load-test advice are below in this section's notes): (1) a SEEK is limited to 24 hours (`PlaybackState.MAX_POSITION_MS`,
`VALIDATION_ERROR` above it) and the expected position can no longer overflow; before, one signed-in user could send a huge position and, after the next restart, `StartupRecovery` failed with `bigint out of range` at every start. The recovery SQL clamps the
position and a failed recovery is logged instead of stopping the application. (2) A media token needs a CONNECTED member (before, a reserved seat was enough, so a person could join a public room over REST, get a token, and stay in the call
after the 30 second reservation ran out); a reservation that runs out now sends `MemberExpired`, and `MediaCleanup` takes the person out of the call. Tests written first and seen failing; breaking each of the four changes turned a test red.
Not fixed yet, from the same audit (in order): `StartupRecovery` would disconnect the members of a still running old instance if Render overlaps two instances while deploying (to check on Render); a `detach` that fails while the database hiccups leaves a
member CONNECTED until a restart; no limit per address on the sockets waiting for `AUTH` (200 in all); one busy room can hold the whole pool of 5 (no `lock_timeout`); memory settings for 512 MB (`MaxRAMPercentage=70`) not measured on the real size; no rate limit on create,
join and media-token. Load: the Java load tests cover correctness and relative capacity; the gaps are the real environment (Render free 0.1 CPU, Supabase round trip, a real token, a restart with rooms open), to be measured by running the image with `--cpus=0.1 --memory=512m`
and by a small smoke run against the deployed site; local numbers (p95 10 ms, 3.7 s to reconnect) are not valid for production.

Audit item 1, limits against overload (2026-12-14; backend `./gradlew test` run before the commit, frontend `npm test` and lint clean): (a) at most 20 sockets from one client address may wait for their `AUTH` at once
(`app.websocket.max-pending-per-address`; the 200 in all stays), counted by `RoomConnections.addPending`; (b) a caller waits at most 2 seconds for a room that others hold (`SET LOCAL lock_timeout` through `set_config` in the room frame,
`app.watch-party.lock-timeout`), then gets `RoomBusyException`: 503 `SERVICE_UNAVAILABLE` over HTTP and the socket error `SERVICE_UNAVAILABLE` (the socket stays) over WebSocket, so one busy room cannot hold the whole pool of 5;
(c) a limit per signed-in user on creating a room (10 a minute) and on joining one and asking for a media token (30 a minute each, counted apart): 429 `RATE_LIMITED` (`UserRateLimitInterceptor`, in memory, one instance). Tests written
first and seen failing (`RoomConnectionsPendingTests`, `RoomSocketPendingPerAddressTests`, `RoomOperationsLockTimeoutTests`, `RoomsRateLimitTests`); breaking each (per-address check, the lock timeout, its translation, the join limit) turned a test
red. The tests and the load tests set the limits out of reach (`build.gradle.kts`, `LoadEnvironment`). Not done from the audit: the old-instance overlap on deploy, the zombie CONNECTED after a failed `detach`, and the sizes for 512 MB.

Audit item 2, a failed release no longer leaves a member CONNECTED (2026-12-14): when a socket closed at a moment the database failed, `detach` was only logged, and nothing but a restart would ever turn that row back (the sweeper looks at
reservations, not at CONNECTED rows), so a Host could not be replaced and the room ran for hours with nobody at the remote. `DetachRetries` (in `ws`) now remembers the failed release (user, room, connection) and a job every 5 seconds
(`app.watch-party.detach-retry.interval`) tries again until it works; repeating is safe because the room releases a connection only while it is still the member's current one. It remembers only connections this instance saw, so a member of
another instance is never touched (this is why it is not a sweep of every CONNECTED row without a socket); it gives up after an hour and holds at most 10,000. Tests first and seen failing: `DetachRetriesTests` (5), `RoomSocketDetachFailureTests` (a real socket
closing while the release fails); removing the remembering, the removal after success and the giving up each turned a test red (the first test of the giving up was too weak and was rewritten). A process that dies between the commit of an attach
and its release is still left to the startup recovery. Not done from the audit: the overlap of two instances on deploy, the sizes for 512 MB, and the load test run (`loadTest`) with the new limits.

Load test in a container sized like Render's free plan (2026-12-14, first attempt): `LoadEnvironment` can now run the server in a container with `-Dload.server.docker=true` (`docker run --cpus` and `--memory`, 0.1 CPU and 512 MB by default; it starts with 2 CPUs and is cut to 0.1 when healthy, because
starting the application from a build classpath over a shared folder took more than 10 minutes at 0.1 CPU). Render's docs list the free web service as 0.1 CPU and 512 MB (their pricing page has one stray 256 MB); the dashboard of this service shows the free-service banner. Result of `JoinContentionLoadTest` there:
**30 joins by one user at once and 300 people for the last seat were all unanswered within the 60 s the client waits** (statuses `{-1=30}` and `{-1=300}`; the same tests answer in 271 ms and 751 ms on the developer machine), and **the container memory sat at 512 of 512 MiB from about 40 s after
the start and stayed there while idle** (not killed: `OOMKilled` false). The server log shows `Connection is not available, request timed out after 9 s (total=5, active=1, idle=4)`: the pool had free connections, so the waiting was for CPU, not for the database. Caveats: these were the first requests
after the start (cold JVM, nothing warmed up), on a Mac where Docker runs in a virtual machine, with `--cpus=0.1` as a hard cap (Render's own sharing may differ), and the stats figure may include page cache. So it shows the direction (a cold free instance is very slow under a burst, and the memory limit leaves no room), not
exact numbers. Next: warm the server first and measure again, and try JVM settings for a small container (C1 only, serial GC, smaller stacks and Tomcat thread pool, a lower `MaxRAMPercentage`); the deployed site must still be checked by hand.

Small plan, second round (2026-12-14, one run of each setting, so noisy; same container as above, 0.1 CPU and 512 MB, `SmallPlanLoadTest`: 40 joins one after another from the first request, then 300 people for the last seat): with the Dockerfile's setting today (`MaxRAMPercentage=70`)
the first three answers took 60 s (timeout), 50 s and 4.5 s, then about 1 to 1.7 s each (p50); the 300 for one seat gave 140 x 503, 157 x no answer in 60 s, 1 x 200, 2 x 409. With JVM settings for a small container (`MaxRAMPercentage=50 -XX:TieredStopAtLevel=1 -XX:+UseSerialGC -Xss512k
-XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m` and `server.tomcat.threads.max=50`) the first answers took 10 s, 0.4 s and 0.3 s, then about 0.8 to 1 s each; the 300 gave 257 x 503 (fast, from the 5 s pool and 2 s room-lock limits), 39 x 409, 2 x 200 (the second winner is not a bug: the first winner's 30 second
reservation ran out while the contest was still being served, which took 30 s or more), 2 x no answer; the container memory (`docker stats`, which may include file cache of the mounted jars) was 482 MiB median and 512 at most with the old setting, 437 median and 506 at most with the new. Reading: at a tenth of a processor one
request costs about a second, so such a server serves about one join a second and a burst of N takes about N seconds; the limits turn the excess into quick 503s instead of hanging (right), nobody gets a second seat, and the settings for a small container help the first minutes and the memory but do not change the order of magnitude. The numbers are a lower bound
(a Mac, Docker in a virtual machine, a hard cap of 0.1 CPU, the database in the same machine), the real Render free plan is still to be checked by hand. These settings are now the default of the `Dockerfile` (`JAVA_TOOL_OPTIONS`, replaceable in Render's environment) and `server.tomcat.threads.max` is 50 (`TOMCAT_MAX_THREADS`).

Known concerns: the home page now makes about 4 provider calls (the provider answered HTTP 429 once when called many times
in a row); the trailer embed depends on YouTube allowing embedding, and its centre pause and previous/next buttons still
show; the theme cover cards pick a recently updated movie of this year, not the best known one.

Still to check by hand (not done yet): the Authentication items listed above (rename in "Hồ sơ", session after a reload,
sign-out, a new account with a display name), the watch page for a guest, the no-source and provider-failure states, full
screen and the auto-hiding controls, touch and phone layout, Safari, the new "Năm" row, cinema and anime pages and hero, and the
`/together` page and the coming-soon dialog in the light theme and on a phone (checked only in the dark theme on a wide screen).

Improve later (not blocking Watch Party): a TV Shows list; the total episode count on cards (the provider's lists do not carry
it, only the detail does); a quality selector (every stream has one level today); dropping `loop` and `playlist` from the
trailer embed to try to lose its arrows; a fuller synopsis source such as TMDb (KKPhim cuts some synopses
itself); the year on the home rows' "Xem tất cả" links; a trending signal (the rating counts are cumulative, so the hero
favours well-known titles over this week's hits).

After Watch Party (decided 2026-11-28; none of these is started):

- A search of our own: today the quick search and the movie page search pass the keyword to the provider
  (`/v1/api/tim-kiem`), which matches titles without accents but not the cast or a typo. A typo tolerant search with our own
  ranking needs an index in PostgreSQL (`pg_trgm` or full text search) fed from the provider.
- Sign in with Google (a Supabase OAuth provider and a Google Cloud client whose consent screen is published); the backend needs
  no change, but the display name must be read from the Google metadata in `ProfileProvisioner`.
- Skip intro: KKPhim has no markers. Options are community data (AniSkip for anime by MyAnimeList id, TheIntroDB; neither
  tried with KKPhim titles, whose files may differ in timing) or a fixed skip button; it changes the API and a room must keep
  everyone in sync.
- An actor page: KKPhim gives only the names. Photo and biography could come from TMDB (the detail carries `tmdb.id`), and the
  list of movies from an own actor to movie index; names would need normalizing.
- Scheduled rooms ("sắp bắt đầu"): the user wants to schedule a watch time for a room. Not in the MVP design (a room is only
  `ACTIVE` or `ENDED`, `watch-party.md` §2.2), so it needs a new state or a start time column, a `V2` migration, rules for who
  may join early and for when the four hour limit starts, and updates to `requirements.md`, `database.md` and `api.md`. The
  sample `/together` page already shows the "Sắp bắt đầu" label; remove or rename it when the page is wired to the real API.
- Room name and a chosen capacity: the MVP has neither (`api.md` §2.3 A has no `name`, and the capacity is the fixed 6 of FR-ROOM-03,
  with no `capacity` column). The sample room screen and `/together` cards show a room name; drop it when wiring the real API.
  Adding them later is cheap: an optional `name` column and a `capacity` column (default 6) in a `V2` migration, new optional fields in
  the create request, the snapshot and the public summary (FR-PUB-05 limits what a public room shows, and a name typed by a user
  raises abuse and privacy questions). Keep the capacity in one place in the code so it can later be read from the room.
- A backend cache with a few minutes of expiry (Caffeine behind `MovieProvider`, never for `playback`).
- Trailers that YouTube blocks (for example by a copyright claim) show YouTube's error page in the hover preview, and oEmbed
  cannot tell them apart (it answers 200); use the IFrame API, show the trailer only once it is playing, and keep the poster on
  an error or after a few seconds.

## Blockers

- Production restarts when the database hiccups (seen 2026-12-01; the code fix is done on 2026-12-13, see Phase 6 above; the Render health check setting still has to be changed by hand to `/actuator/health/liveness` after the next deploy): Render's HTTP health check on
  `/actuator/health` timed out (5 seconds) because that endpoint checks the database, and Hikari had lost its connections
  (`This connection has been closed`, then `Connect timed out` to the Supabase pooler), so each check waited 15 to 30 seconds
  and Render restarted the instance (startup alone takes about 143 seconds on the free plan). Planned fix, test first: point
  Render's health check at a liveness-only path (`/actuator/health/liveness`, allowed in `SecurityConfig` like the health
  endpoint, with `HealthEndpointAccessTests`), set Hikari `max-lifetime` below the pooler's idle cut and a `keepalive-time`, and
  lower `connection-timeout` so a database failure fails fast. The Render setting must be changed by hand. Not yet verified: what
  Render's Events and the Supabase logs show around 17:49 to 17:50 UTC.
- Provider rights: `BR-MOV-03` requires usage rights for production playback, and KKPhim is unofficial with no license
  guarantee. Treat it as a development and demo source until rights are confirmed.

## Next Task

Catalog behavior 1 (pure rules) is done: `Paging` (defaults, limits, 400 on invalid values) and `MovieType` in
`catalog/domain`, and the KKPhim-specific mapping (`single` is a MOVIE and every other type a SERIES, provider pages
start at 1, `hasNext`, absolute image URLs) in `catalog/infrastructure`. Verified with `./gradlew test` (98 tests
pass). Adapter use of the provider: lists and search come from `/v1/api/danh-sach/{slug}` and `/v1/api/tim-kiem`
(`/v1/api/danh-sach/phim-moi-cap-nhat` has `type` and categories, unlike the older `/danh-sach/phim-moi-cap-nhat`), and
details from `/phim/{slug}`.

Behavior 2a (browse and search) is done: `MovieProvider.browse` and `KKPhimProvider` (`RestClient`) read lists from
`/v1/api/danh-sach/{phim-moi-cap-nhat|phim-le|phim-bo}` and search from `/v1/api/tim-kiem`, with `category`, `country`,
`page` and `limit` (the provider ignores a `type` parameter, so type picks the list). User values go in as URI
variables so they are encoded. Verified with `./gradlew test` (104 tests pass) against a local fake provider
(`FakeProviderServer`), and once with a throwaway test against the real API (lists, filters, search with `&` and
accents). Not done yet: provider failures and timeouts (behavior 3), details with episodes (2b), playback source (2c).

Behavior 2b (details with episodes) is done: `MovieProvider.detail` returns `Optional<MovieDetail>`, empty when the
provider answers 404. `KKPhimProvider` reads `GET /phim/{slug}`, removes HTML from the description
(`KKPhimMapping.plainText`; the real descriptions all contain HTML), and merges the episodes of several servers once
per slug, first server wins. Verified with `./gradlew test` (116 tests pass) and once with a throwaway test against the
real API (24 movies: clean descriptions, episodes and posters present, unknown slug is empty).

Catalog code is grouped as `domain/movie`, `domain/browse` and `infrastructure`, and the security tests that sat at
the test root now live in `config` (see `architecture.md`). The provider's JSON records are in `KKPhimResponses`.

Behavior 2c (playback source) is done: `MovieProvider.playbackSource(movieId, episodeId)` returns
`Optional<PlaybackSource>` (HLS); `KKPhimProvider` picks the first server that has an `.m3u8` link for the episode and
ignores a link that is not an http(s) `.m3u8` URL or is an embed page. Verified with `./gradlew test` (124 tests pass) and
once with a throwaway test against the real API (24 of 24 episodes resolved). The backend does not check that the stream
plays; that is for the frontend stage.

Behavior 3 (provider failures) is done at the adapter level: `KKPhimProvider` uses a connect timeout (3 s) and a read
timeout (5 s), and wraps every client failure (timeout, refused connection, 5xx, 4xx other than 404, a body that is not
JSON, a list without `data`) in `ProviderUnavailableException`; a 404 stays an empty `Optional`. Verified with
`./gradlew test` (131 tests pass) against the fake provider, which can now answer with an error status or slowly. The
timeouts are not configurable from `application.yaml` yet, and the HTTP codes (`PROVIDER_UNAVAILABLE`,
`MOVIE_NOT_FOUND`) are produced later by the web layer.

Behavior 4 (`GET /movies`) is done: the `Catalog` service, `MoviesController`, `CatalogExceptionHandler` (400, and 503
`PROVIDER_UNAVAILABLE`), `CatalogConfig` (the provider bean from `application.yaml`), `GlobalExceptionHandler` now also
maps an invalid parameter value to 400, and `SecurityConfig` makes `GET /api/v1/movies` public. Decisions: `GET /movies`
uses the single configured provider (no `providerKey` parameter); an unavailable provider is 503; watching a movie
(`playback`) stays authenticated (option A). Verified with `./gradlew test` (139 tests pass) and by running the application
against the real provider (public calls, filters, search, bad parameters).

Behavior 5 (`GET /movies/{providerKey}/{movieId}`) is done: public; `Catalog.detail` answers 404 `MOVIE_NOT_FOUND` when
the `providerKey` is not the configured provider (the provider is not called) or the provider does not know the movie.
`SecurityConfig` permits `/api/v1/movies/*/*`, which does not match `/playback`. Verified with `./gradlew test` (143
tests pass).

Behavior 6 (`GET /catalog/home`) is done: public, derived from one `browse` call (`featured` = first 5, one section
`new-updates`). Verified with `./gradlew test` (147 tests pass).

Behavior 7 (`GET /movies/{providerKey}/{movieId}/playback`) is done: authenticated (it is not matched by the public
`/movies/*/*` rule; a test with a widened matcher turned red, so it guards this). Same 404 `MOVIE_NOT_FOUND` rules as the
details; a missing `episodeId` is 400 `VALIDATION_ERROR` (new handler in `GlobalExceptionHandler`). Verified with
`./gradlew test` (153 tests pass).

Behavior 8 (access rules) is done: `CatalogAccessRulesTests` lists every catalog route with and without a token (and
the CORS preflight); closing the home route made it fail. The `SecurityConfig` Javadoc and `setup.md` were updated.
Verified with `./gradlew test` (161 tests pass).

The catalog backend (behaviors 1 to 8) is done and was checked against the real provider on 2026-11-23: home, details,
404s, playback (200 with a real token) and 503 with a dead provider address. The provider is sometimes slow or fails;
the cause of every 503 is logged as WARN. Desktop Chrome cannot reliably play an `.m3u8` link by itself, so the frontend needs
hls.js (the stream host sends `Access-Control-Allow-Origin: *`).

Next: the frontend, built in one go (both milestones' UI). Plan: the user designs it in Figma Make, the Figma MCP
plugin (`figma@claude-plugins-official`, authenticated as the Figma user `tcthanh`, seat View) is already installed;
then the generated code is brought into `frontend/` (React 19, Vite, TypeScript, oxlint; no router or UI library yet)
and wired to the API: Supabase client (register with a display-name field, sign in, sign out), catalog screens, the
hls.js player, `GET` and `PATCH /me`. Still to check there: a new account whose sign-up carries `data.display_name`.
Closing the Authentication milestone box needs those login screens.

Frontend conventions were agreed on 2026-11-23: feature-first structure and rules in `docs/architecture/conventions.md`,
short summary in `CLAUDE.md`. The folders are created as the work reaches them.

Frontend slice 1 (foundation) is done: React Router (routes `/`, `/movies`, `/movies/:providerKey/:movieId`,
`.../watch`, `/together`, 404), design tokens with a light and a dark pastel theme (saved choice, system default, no
flash on load), the Nunito font, header (menu, mega menus, mobile drawer, theme toggle) and footer, ported from the
Figma Make prototype with the round-3 design fixes (no trailing dots, no gradient on the wordmark, no sparkle).
Vitest was added for pure logic (filter-to-URL helpers and the highlighted menu item; 14 tests). Verified with
`npm run lint`, `npm test`, `npm run build`, and in Chrome. Decisions: the menu hides Chiếu rạp, Anime and TV Shows
until the backend can list them (KKPhim has the lists `phim-chieu-rap`, `hoat-hinh`, `tv-shows`, but `GET /movies`
only maps new, single and series; Anime is the `hoat-hinh` list, not a genre); genre and country menus use the real
KKPhim names and slugs (no "Mỹ", it is "Âu Mỹ"). Placeholders remain for every page, the search button only opens
`/movies`, and Đăng nhập / Đăng ký do nothing yet. Frontend slice 2a (home page) is done: `shared/lib` has the API client (`apiGet`, problem+json errors mapped to Vietnamese
messages, `useAsync`), `features/catalog` has the types, API calls and the home screen (hero from `featured` with the
selected movie's detail loaded for the synopsis and the poster as a blurred backdrop, interest cards linking to genre
and country filters, one row for the home response and independent rows for single movies, series and the family
genre), and `features/party` has the Watch Together strip; every room action opens the shared "coming soon" dialog.
`config/env.ts` now reads the `VITE_*` values lazily (`checkEnv()` still fails fast at startup) so unit tests can import
modules that use it. Verified with `npm run lint`, `npm test` (24 tests), `npm run build`, and in Chrome against the
running backend (real posters and synopsis, thumbnail switching, dialog, dark theme, card to detail route). Not checked:
the error and retry states of the rows (no provider failure was provoked). Not in the design because the API has no
data for it: "Đang thịnh hành", ratings, quality badges. Hero background: the movie detail now carries `backdropUrl` (KKPhim's landscape `thumb_url`, 780x439; the portrait poster
is only 344x484 and looked bad stretched). Added to `MovieDetail`, the KKPhim mapping and `api.md` §2.2 (list items still
carry only `posterUrl`); `./gradlew test` passes (162 tests). The hero shows the image full width with the five thumbnails
at the bottom right and falls back to the poster when a movie has no landscape image. Verified in Chrome against the
running backend. The image is upscaled about 2x on wide screens, so it is soft rather than razor sharp.
Home `featured` now prefers movies released this year (or later), any type, then fills from the rest in the provider's
order (`Featured.pick` with the injected `Clock`; `api.md` §2.2 updated), because the provider sorts by last update and an
old series with a new episode used to lead the hero. `./gradlew test` passes (169 tests); checked on the running backend:
all five featured movies are from 2026 while `new-updates` keeps the provider's order.

Frontend slice 2b is done: the browse page (`/movies`) with the title for the current filters, a search field, a filter
panel (type, genre, country; choices are applied with a button and kept in the URL together with `q` and `page`), removable
filter chips, a 24-movie grid and numbered pagination that never shows a last page number (the API only has `hasNext`);
the quick search palette (button or Cmd/Ctrl+K, six suggestions, keyboard navigation) opened from the header and the
mobile drawer; and the hover preview on every movie card (opens after 300 ms on devices with a mouse, shows the landscape
image, synopsis and actions; details are cached for the visit by `memoAsync`). The unit tests cover the URL and page
helpers, the title, the page window, the cache and the popup position (45 tests). Verified with `npm run lint`,
`npm test`, `npm run build`, and in Chrome against the running backend (apply filters, page 2, search with results and
with none, palette with keyboard, popup content and closing). Not checked: the error and retry states, the mobile
layout, and touch behaviour (the browser window of the session could not be resized). A search ignores the type filter
(the API says so) although the chip stays visible. Next: slice 2c (movie detail page with episodes), then slice 3
(login and profile), slice 4 (player), slice 5 (Xem chung mock).

WebSocket `AUTH` and token renewal belong to the WebSocket milestone.

## Notes

Update progress after completing meaningful tasks or milestones. Record only verified progress.
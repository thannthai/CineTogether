# CineTogether

[![CI](https://github.com/thannthai/CineTogether/actions/workflows/ci.yml/badge.svg)](https://github.com/thannthai/CineTogether/actions/workflows/ci.yml)

CineTogether is a movie-watching web application built around one idea: films are better with other people. You can
browse and watch movies on your own, or in private and public Watch Party rooms where people watch the same film in
sync, chat, and see and hear each other while it plays.

## Features

**Watch Alone** (implemented)

- Browse the catalog by newest, single films, series, cinema releases and anime; filter by genre, one or several
  countries, and release year; search by title.
- A home page with a hero of well-known films of the year, themed shortcuts and rows of recent releases.
- Movie details with episodes, quality and episode-progress labels, and a hover preview that plays the trailer.
- A custom HLS player: seek, play/pause, volume, playback speed, picture-in-picture, full screen, keyboard shortcuts,
  next and previous episode, and remembered preferences.
- Sign up, sign in and a profile name through Supabase Auth; light and dark themes.
- Continue watching (the place where you stopped), the most watched movies, and your watch time and streaks.

**Watch Together** (implemented; the checks that need several real people on the deployed site are still being done,
see `docs/development/progress.md`)

- Private rooms joined by an invitation link or code, and public rooms discovered in a list (visitors can preview them
  without an account). A room holds up to 6 people and lives at most 4 hours.
- One Host controls the shared playback (play, pause, seek, change movie or episode); everybody else follows it. Host
  transfer, removing a member, and automatic recovery when the Host or the server loses its connection.
- Realtime chat with a short history, and camera and microphone for the people in the room, carried by LiveKit (an
  SFU); each person turns their own on.
- Everything is enforced on the backend: membership, the Host's authority, limits per address and per user.

## Tech Stack

| Area     | Technology                                                                               |
|----------|------------------------------------------------------------------------------------------|
| Backend  | Java 21, Spring Boot 4, Spring Modulith (modular monolith), Spring Data JPA, Flyway      |
| Database | PostgreSQL 17                                                                            |
| Security | Spring Security as a resource server, Supabase Auth JWT (ES256), stateless Bearer tokens |
| API      | REST with `application/problem+json` errors; native WebSocket for Watch Party            |
| Media    | LiveKit Cloud (SFU) for camera and microphone; the backend only issues access tokens     |
| Frontend | React 19, TypeScript, Vite, React Router, hls.js, livekit-client, supabase-js            |
| Hosting  | Vercel (frontend), Render (backend, Docker), Supabase (database and authentication)      |
| Tests    | JUnit and Testcontainers (real PostgreSQL) on the backend, Vitest on the frontend        |
| Build    | Gradle Kotlin DSL, npm                                                                   |

## Architecture

- **Backend** (`backend/`): a Spring Modulith application. The `identity` module owns user profiles; the `catalog`
  module reads movies, details and playback sources through a replaceable provider adapter, and the provider is never
  called inside a database transaction; `watchprogress` and `viewing` keep continue watching and viewing statistics;
  `watchparty` holds the rooms, the WebSocket and the shared playback. Every change to an existing room runs in one
  short transaction that locks the room row first. Module boundaries are verified by a test.
- **Frontend** (`frontend/`): feature-first structure (`features/catalog`, `watch`, `auth`, `party`), each with its own
  `api/`, `components/`, `hooks/`, `lib/` and `pages/`, and one stylesheet per component.
- **Documentation** (`docs/`): product requirements, architecture, API and database design, the Watch Party design, and
  development notes.

## Getting Started

You need JDK 21, Docker, Node.js with npm, and a Supabase project for authentication. The short version:

```bash
cp backend/.env.example backend/.env                  # database password and Supabase URL
cp frontend/.env.example frontend/.env.local          # Supabase URL and key, API base URL
(cd backend && docker compose up -d)                  # PostgreSQL
(cd backend && ./gradlew bootRun)                     # API on http://localhost:8080
(cd frontend && npm ci && npm run dev)                # app on http://localhost:5173
```

The full, verified instructions are in `docs/development/setup.md`.

## Tests

```bash
(cd backend && ./gradlew test)      # needs Docker for the Testcontainers PostgreSQL
(cd frontend && npm test)
(cd backend && ./gradlew loadTest)  # load tests against a separate server process (a few minutes; see setup.md)
```

The same tests run on every push and pull request in GitHub Actions (`.github/workflows/ci.yml`): the backend tests, and the
frontend lint, tests and build. The load tests are not part of it.

## Documentation

| Document                            | Content                                  |
|-------------------------------------|------------------------------------------|
| `docs/product/requirements.md`      | Scope and business rules                 |
| `docs/architecture/architecture.md` | Architecture and module boundaries       |
| `docs/architecture/conventions.md`  | Frontend structure and style conventions |
| `docs/design/database.md`           | Persistence and transaction rules        |
| `docs/design/api.md`                | REST and WebSocket contracts             |
| `docs/design/watch-party.md`        | Synchronization, lifecycle and recovery  |
| `docs/development/setup.md`         | Local development setup                  |

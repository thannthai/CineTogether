# CineTogether

**Watch a movie together, in sync, from anywhere.** Private and public Watch Party rooms with a Host-controlled shared
player, realtime chat, and camera and microphone, on a Spring Boot modular monolith built to stay correct under
concurrency and failure.

[![GitHub Actions](https://img.shields.io/badge/GitHub_Actions-2088FF?style=flat-square&logo=githubactions&logoColor=white)](https://github.com/thannthai/CineTogether/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-21-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-4169E1?style=flat-square&logo=postgresql&logoColor=white)
![WebSocket](https://img.shields.io/badge/WebSocket-native-0A66C2?style=flat-square)
![LiveKit](https://img.shields.io/badge/LiveKit-WebRTC_SFU-1F1F1F?style=flat-square)
![React](https://img.shields.io/badge/React-19-20232A?style=flat-square&logo=react&logoColor=61DAFB)
![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=flat-square&logo=typescript&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-2496ED?style=flat-square&logo=docker&logoColor=white)

## Overview

CineTogether is a movie-watching platform that brings people together through films. Users can watch movies
individually, create private watch parties with friends, or discover public rooms to meet and connect with others who
share their interest in cinema.

Watch parties are designed to combine synchronized playback, real-time chat, and voice and video communication in a
shared virtual room. Each participant streams the movie through their own player, while the server coordinates playback
across the room.

Behind this experience are shared state, concurrent requests, and connections that can fail at any moment. The core
engineering challenges are:

- **Concurrency:** When multiple users compete for the last available seat, only one gets it.

- **Authority:** The server enforces Host privileges and playback permissions, even as participants leave, disconnect,
  or reconnect.

- **Consistency:** Playback state is server-authoritative, and stale or duplicated commands never overwrite newer
  states.

- **Recovery:** Rooms handle connection failures, application restarts, and database failures without becoming stuck in
  an invalid state.

See [Engineering Highlights](#engineering-highlights) for the implementation details, design decisions, and tests behind
these guarantees.

## Features

**Watch Together** (the heart of the project)

| Who     | What they can do                                                                                                                                      |
|---------|-------------------------------------------------------------------------------------------------------------------------------------------------------|
| Visitor | Browse and preview public rooms without signing in. Private rooms remain hidden from public discovery.                                                |
| Member  | Join public rooms directly or join private rooms via an invite link. Watch movies in sync, chat in real time, and use camera and microphone features. |
| Host    | Play, pause, seek, change the movie or episode, hand the room over, remove a member, end the room                                                     |

- Rooms are PRIVATE or PUBLIC, hold up to 6 people, and live at most 4 hours (15 minutes after the last person leaves).
- Realtime chat with a short history, and camera and microphone through LiveKit; each person turns their own on.
- Automatic recovery: a 30 second reservation for a lost connection, Host failover, and repair after a server restart.

**Watch Alone** (the supporting part)

Movie data comes from an external provider API behind a replaceable adapter. On top of it: browsing and searching the
catalog, a custom HLS video
player, resuming from the last saved playback position, and viewing statistics. Sign-in is handled by Supabase Auth.

## Architecture

```mermaid
flowchart LR
    subgraph Browser["Web client · React · Vercel"]
        UI["Pages and room UI"]
        Player["hls.js player + room sync"]
        LK["livekit-client"]
    end

    subgraph Backend["Backend API · Spring Boot · Render"]
        API["REST controllers"]
        WS["Room WebSocket"]
        Party["watchparty"]
        Catalog["catalog"]
        Progress["watchprogress · viewing"]
        Identity["identity"]
    end

    DB[("PostgreSQL · Supabase<br/>Flyway migrations")]
    Auth["Supabase Auth<br/>JWT · ES256 · JWKS"]
    Provider["Movie provider API"]
    SFU["LiveKit Cloud · SFU"]
    UI -- " REST /api/v1 + Bearer token " --> API
    UI -- " WebSocket /ws/rooms/{id} " --> WS
    UI -- " sign in " --> Auth
    API -. " verify token " .-> Auth
    API --> Party
    API --> Catalog
    API --> Progress
    API --> Identity
    WS --> Party
    Party -- " check the movie " --> Catalog
    Party -- " display names " --> Identity
    Party --> DB
    Progress --> DB
    Identity --> DB
    Catalog -- " adapter, never inside a transaction " --> Provider
    Player -- " HLS stream " --> Provider
    LK -- " camera + microphone (WebRTC) " --> SFU
    Party -. " remove people from the call " .-> SFU
```

- **Modular monolith.** `identity`, `catalog`, `watchparty`, `watchprogress` and `viewing` are Spring Modulith modules,
  and a test
  verifies their boundaries. Business rules live in pure `domain` classes, apart from controllers and persistence.
- **One lock per room.** Every change to an existing room runs in one short transaction that locks the room row first,
  so joins,
  leaves, transfers, playback commands and timeouts are serialized. Waiting for a busy room is capped at 2 seconds, so
  one hot room
  cannot hold up the others.
- **Tell people only what committed.** Changes are broadcast from events published after the transaction commits.
- **External calls stay out of transactions.** The movie provider and LiveKit are never called while a database
  transaction is open.
- Details: [`docs/architecture/architecture.md`](docs/architecture/architecture.md),
  [`docs/design/watch-party.md`](docs/design/watch-party.md), [`docs/design/api.md`](docs/design/api.md).

## Data Model

```mermaid
erDiagram
    app_users ||--o{ watch_rooms: hosts
    app_users ||--o{ room_memberships: joins
    app_users ||--o{ room_chat_messages: sends
    watch_rooms ||--o{ room_memberships: has
    watch_rooms ||--|| room_playback_states: has
    watch_rooms ||--o{ room_chat_messages: has
    app_users ||--o{ watch_progress: resumes
    app_users ||--o{ movie_views: watches
    app_users ||--o{ user_watch_days: records
    app_users ||--o| user_watch_stats: summarizes

    app_users {
        uuid id PK
        varchar display_name
        timestamptz created_at
        timestamptz updated_at
    }

    watch_rooms {
        uuid id PK
        varchar invite_code UK
        varchar visibility
        uuid host_user_id FK
        varchar status
        timestamptz created_at
        timestamptz expires_at
        timestamptz empty_since
        timestamptz ended_at
        varchar end_reason
    }

    room_memberships {
        uuid id PK
        uuid room_id FK
        uuid user_id FK
        varchar status
        timestamptz joined_at
        timestamptz status_changed_at
        uuid connection_id
        timestamptz reconnect_deadline_at
    }

    room_playback_states {
        uuid room_id PK, FK
        varchar provider_key
        varchar movie_external_id
        varchar episode_external_id
        varchar status
        bigint position_ms
        timestamptz reference_at
        bigint version
    }

    room_chat_messages {
        bigint id PK
        uuid room_id FK
        uuid sender_user_id FK
        varchar content
        timestamptz created_at
    }

    watch_progress {
        uuid user_id PK, FK
        varchar provider_key PK
        varchar movie_external_id PK
        varchar episode_external_id
        bigint position_ms
        bigint duration_ms
        varchar title
        varchar original_title
        varchar poster_url
        varchar episode_title
        timestamptz updated_at
    }

    movie_views {
        uuid user_id PK, FK
        varchar provider_key PK
        varchar movie_external_id PK
        timestamptz first_viewed_at
        timestamptz last_viewed_at
        varchar title
        varchar original_title
        varchar poster_url
        smallint release_year
        varchar movie_type
    }

    user_watch_days {
        uuid user_id PK, FK
        date day PK
        int seconds
    }

    user_watch_stats {
        uuid user_id PK, FK
        bigint total_seconds
        int current_streak
        int longest_streak
        date last_active_day
        timestamptz last_heartbeat_at
    }
```

## Engineering Highlights

Each point links to the code or the test that proves it. The key security and concurrency tests were also checked by
breaking the
code on purpose (removing the lock or the guard) and seeing the test fail.

- **Last-seat race.** The room row lock lets exactly one of many concurrent joins take the last seat, and reservations
  count
  toward capacity. Tests: [
  `RoomsJoinConcurrencyTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/application/RoomsJoinConcurrencyTests.java),
  and a load test where 300 people press join for one seat (one 200, 299 "room full", no server error; measured on a
  developer
  machine): [`JoinContentionLoadTest`](backend/src/test/java/com/thanh/cinetogether/load/JoinContentionLoadTest.java).
- **No stale command wins.** Every playback command carries the version it was made against, and two commands for the
  same
  version accept only one ([
  `PlaybackRules`](backend/src/main/java/com/thanh/cinetogether/watchparty/domain/playback/PlaybackRules.java),
  [
  `RoomsRealtimeConcurrencyTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/application/RoomsRealtimeConcurrencyTests.java)).
  Two Host transfers at once commit only one
  ([
  `RoomsHostConcurrencyTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/application/RoomsHostConcurrencyTests.java)).
- **Authorization on the backend, always.** The user is the token's subject, never a field of the request; Host-only
  actions
  are checked under the room lock, and playback commands also against the Host's current connection; public discovery
  never exposes
  private rooms, invitation codes or who is inside (only the Host's name is shown) ([
  `RoomAccessRulesTests`](backend/src/test/java/com/thanh/cinetogether/config/RoomAccessRulesTests.java),
  [`PublicRoomsLeakTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/web/PublicRoomsLeakTests.java)).
- **Commit, then broadcast.** Nobody is told about something that was rolled back
  ([`RoomEvent`](backend/src/main/java/com/thanh/cinetogether/watchparty/application/RoomEvent.java),
  [`RoomEventBroadcaster`](backend/src/main/java/com/thanh/cinetogether/watchparty/ws/RoomEventBroadcaster.java)).
- **Recovery by design.** A sweeper ends rooms and releases reservations that ran out of time, startup recovery repairs
  rooms after a
  restart, a Host who loses the connection pauses the room, and a release that failed while the database hiccuped is
  retried
  ([`RoomSweeperTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/application/RoomSweeperTests.java),
  [
  `StartupRecoveryTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/infrastructure/StartupRecoveryTests.java),
  [`DetachRetriesTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/ws/DetachRetriesTests.java)).
  A full journey (create, join, play, chat, kick, Host leaves, end, reconnect) runs against a real server:
  [`WatchPartyJourneyTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/ws/WatchPartyJourneyTests.java).
- **Built to fail fast under load.** Per-address and per-user rate limits, a cap on sockets waiting to authenticate, and
  a
  2 second limit on waiting for a busy room's lock, so one hot room cannot hold the small database pool; the excess gets
  a quick
  503 or 429 instead of hanging
  ([
  `RoomOperationsLockTimeoutTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/application/RoomOperationsLockTimeoutTests.java),
  [`RoomsRateLimitTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/web/RoomsRateLimitTests.java)).
- **Camera and microphone without carrying media.** A hosted SFU (LiveKit) instead of a peer-to-peer mesh, so each
  person uploads
  one stream. The backend only decides who may join: a 2 minute token for one room that allows camera and microphone
  only, and it
  removes people from the call when they leave, are kicked, lose their seat, or the room ends
  ([
  `LiveKitMediaProvider`](backend/src/main/java/com/thanh/cinetogether/watchparty/infrastructure/LiveKitMediaProvider.java),
  [
  `LiveKitMediaProviderTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/infrastructure/LiveKitMediaProviderTests.java),
  [
  `MediaCleanupWiringTests`](backend/src/test/java/com/thanh/cinetogether/watchparty/application/MediaCleanupWiringTests.java)).
- **Tested against real infrastructure.** 980+ backend tests on a real PostgreSQL through Testcontainers, 270+ frontend
  tests, both run in CI on every push, and load tests that start the real application as its own process and drive it
  with hundreds of
  WebSocket and HTTP clients ([
  `ManyRoomsLoadTest`](backend/src/test/java/com/thanh/cinetogether/load/ManyRoomsLoadTest.java):
  960 sockets, no lost message on a developer machine).
- **Honest about limits.** The load tests were also run in a container sized like the free hosting plan (0.1 CPU, 512
  MB): there
  one join costs about a second (a rough lower bound), so a burst is served at roughly that pace and the rest is
  answered 503 quickly. The numbers and
  the caveats are in [`docs/development/progress.md`](docs/development/progress.md) and
  [`docs/development/setup.md`](docs/development/setup.md).

## Tech Stack

| Layer            | Choices                                                                       |
|------------------|-------------------------------------------------------------------------------|
| Backend          | Java 21 · Spring Boot 4 · Spring Modulith · Spring Data JPA · Spring Security |
| Data             | PostgreSQL 17 · Flyway                                                        |
| Auth             | Supabase Auth · JWT (ES256)                                                   |
| Realtime & media | WebSocket · LiveKit (WebRTC SFU)                                              |
| Frontend         | React 19 · TypeScript · hls.js                                                |
| Testing          | JUnit 5 · Testcontainers · Vitest                                             |
| Hosting          | Vercel (frontend) · Render (backend) · Supabase (database, auth)              |
| CI & containers  | GitHub Actions · Docker                                                       |

## Getting Started

You need JDK 21, Docker, Node.js with npm, and a free Supabase project for sign-in (copy its project URL and publishable key).
LiveKit is optional: without it everything works except camera and microphone.

```bash
cp backend/.env.example backend/.env                  # database password, Supabase URL, optional LiveKit keys
cp frontend/.env.example frontend/.env.local          # Supabase URL and publishable key, API base URL
(cd backend && docker compose up -d)                  # PostgreSQL 17

cd backend && ./gradlew bootRun                       # Flyway creates the schema; API on http://localhost:8080

cd frontend && npm ci && npm run dev                  # app on http://localhost:5173
```

To try a Watch Party, sign up two accounts and open the app in two browser windows (one of them private).

The full, verified instructions are in [`docs/development/setup.md`](docs/development/setup.md).

## Testing

- **Backend:** JUnit 5 on a real PostgreSQL through Testcontainers. Unit tests for the pure room rules, integration tests for every
  room operation, concurrency tests for the races (last seat, Host transfer, stale commands), and end-to-end tests that drive a
  real server with real WebSocket clients.
- **Frontend:** Vitest for the pure logic: playback sync, reconnect backoff, and the WebSocket client with a fake socket and timers.
- **Load:** Java load tests start the application as its own process and drive it with real HTTP and WebSocket clients. They can
  also run the server in a container sized like the free hosting plan.

```bash
(cd backend && ./gradlew test)      # needs Docker for the Testcontainers PostgreSQL
(cd frontend && npm test)
(cd backend && ./gradlew loadTest) 
```

## CI

[`ci.yml`](.github/workflows/ci.yml) runs on every push to `main` and on every pull request:

- **Backend:** JDK 21 and `./gradlew test`. Testcontainers runs PostgreSQL on the GitHub runner, and the test report is kept when
  a run fails.
- **Frontend:** Node 24, `npm ci`, lint (oxlint), `npm test`, and the production build (type check included).

A newer push to the same branch cancels the older run. Load tests are not part of CI. The workflow only tests: Vercel and Render
deploy the application.

## Documentation

| Document                                                                 | The question it answers                                  |
|--------------------------------------------------------------------------|----------------------------------------------------------|
| [`docs/product/overview.md`](docs/product/overview.md)                   | What is CineTogether, and who is it for?                 |
| [`docs/product/requirements.md`](docs/product/requirements.md)           | What is in scope, and what are the business rules?       |
| [`docs/architecture/architecture.md`](docs/architecture/architecture.md) | How is the system split into modules?                    |
| [`docs/design/watch-party.md`](docs/design/watch-party.md)               | How do rooms stay in sync, recover and stay consistent?  |
| [`docs/design/api.md`](docs/design/api.md)                               | What are the REST and WebSocket contracts?               |
| [`docs/design/database.md`](docs/design/database.md)                     | What is stored, and what are the transaction rules?      |
| [`docs/architecture/conventions.md`](docs/architecture/conventions.md)   | How is the frontend organized?                           |
| [`docs/development/setup.md`](docs/development/setup.md)                 | How do I run, test and load-test it?                     |
| [`docs/development/progress.md`](docs/development/progress.md)           | What is done, what was measured, and what is still open? |


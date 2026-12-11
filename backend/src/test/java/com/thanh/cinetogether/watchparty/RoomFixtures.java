package com.thanh.cinetogether.watchparty;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Rows for the tests of the public rooms, inserted with SQL so each test states exactly the situation it needs. Times are
 * intervals relative to now ("3 hours"); a deadline is only for DISCONNECTED members (the table's CHECK requires it).
 */
public final class RoomFixtures {

    private final JdbcClient jdbc;

    public RoomFixtures(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // The list of public rooms is global, so the tests of it start from an empty set of rooms (users stay).
    public void clearRooms() {
        jdbc.sql("DELETE FROM room_chat_messages").update();
        jdbc.sql("DELETE FROM room_memberships").update();
        jdbc.sql("DELETE FROM room_playback_states").update();
        jdbc.sql("DELETE FROM watch_rooms").update();
    }

    public UUID user(String displayName) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, :name, now(), now())")
                .param("id", id).param("name", displayName).update();
        return id;
    }

    public RoomBuilder room(String visibility, UUID hostUserId) {
        return new RoomBuilder(visibility, hostUserId);
    }

    // Returns the membership id.
    public UUID member(UUID roomId, UUID userId, String status, String deadline) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id, "
                + "reconnect_deadline_at) VALUES (:id, :room, :user, :status, now() - interval '30 minutes', "
                + "now() - interval '30 minutes', CASE WHEN :status = 'CONNECTED' THEN gen_random_uuid() END, "
                + "CASE WHEN CAST(:deadline AS text) IS NULL THEN NULL ELSE now() + CAST(:deadline AS interval) END)")
                .param("id", id).param("room", roomId).param("user", userId).param("status", status)
                .param("deadline", deadline).update();
        return id;
    }

    // A CONNECTED member through a connection whose id the test knows. Returns the membership id.
    public UUID connectedMember(UUID roomId, UUID userId, UUID connectionId) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id) "
                + "VALUES (:id, :room, :user, 'CONNECTED', now() - interval '30 minutes', now() - interval '30 minutes', :connection)")
                .param("id", id).param("room", roomId).param("user", userId).param("connection", connectionId).update();
        return id;
    }

    public final class RoomBuilder {

        private final String visibility;
        private final UUID hostUserId;
        private String status = "ACTIVE";
        private String createdAgo = "10 minutes";
        private String expiresIn = "3 hours";
        private String emptyAgo;
        private String inviteCode;
        private String providerKey;
        private String movieId;
        private String episodeId;
        private String playbackStatus = "PAUSED";
        private long positionMs;
        private long version;
        private String referenceAgo = "0 seconds";

        private RoomBuilder(String visibility, UUID hostUserId) {
            this.visibility = visibility;
            this.hostUserId = hostUserId;
        }

        public RoomBuilder ended() {
            this.status = "ENDED";
            return this;
        }

        public RoomBuilder createdAgo(String interval) {
            this.createdAgo = interval;
            return this;
        }

        // Negative for a room past its four hours ("-1 hour").
        public RoomBuilder expiresIn(String interval) {
            this.expiresIn = interval;
            return this;
        }

        // When the room became empty, as an interval ago ("20 minutes"); not called while somebody is connected.
        public RoomBuilder emptyAgo(String interval) {
            this.emptyAgo = interval;
            return this;
        }

        public RoomBuilder inviteCode(String code) {
            this.inviteCode = code;
            return this;
        }

        public RoomBuilder selection(String providerKey, String movieId, String episodeId) {
            this.providerKey = providerKey;
            this.movieId = movieId;
            this.episodeId = episodeId;
            return this;
        }

        // The shared playback as it is stored: PLAYING needs a movie chosen (a CHECK of the table); referenceAgo is how long ago the
        // position was set.
        public RoomBuilder playback(String status, long positionMs, long version, String referenceAgo) {
            this.playbackStatus = status;
            this.positionMs = positionMs;
            this.version = version;
            this.referenceAgo = referenceAgo;
            return this;
        }

        public UUID insert() {
            UUID roomId = UUID.randomUUID();
            jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, "
                    + "empty_since, ended_at, end_reason) VALUES (:id, :code, :visibility, :host, :status, "
                    + "now() - CAST(:createdAgo AS interval), now() + CAST(:expiresIn AS interval), "
                    + "CASE WHEN CAST(:emptyAgo AS text) IS NULL THEN NULL ELSE now() - CAST(:emptyAgo AS interval) END, "
                    + "CASE WHEN :status = 'ENDED' THEN now() END, CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                    .param("id", roomId).param("code", inviteCode != null ? inviteCode : "invite-" + roomId)
                    .param("visibility", visibility).param("host", hostUserId).param("status", status)
                    .param("createdAgo", createdAgo).param("expiresIn", expiresIn).param("emptyAgo", emptyAgo).update();
            jdbc.sql("INSERT INTO room_playback_states (room_id, provider_key, movie_external_id, episode_external_id, status, "
                    + "position_ms, reference_at, version) VALUES (:id, :provider, :movie, :episode, :status, :position, "
                    + "now() - CAST(:referenceAgo AS interval), :version)")
                    .param("id", roomId).param("provider", providerKey).param("movie", movieId)
                    .param("episode", episodeId).param("status", playbackStatus).param("position", positionMs)
                    .param("referenceAgo", referenceAgo).param("version", version).update();
            return roomId;
        }

    }

}

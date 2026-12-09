package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.room.PublicRoomPaging;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;

// What a visitor without an account may see of a room (docs/design/api.md §2.4, database.md §4.4): the preview of one PUBLIC room
// and the list of the rooms worth joining. Both only read: no lock, and nothing is ever written, not even the ENDED of a room that
// ran out of time.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PublicRoomsTests {

    @Autowired
    private PublicRooms publicRooms;

    @Autowired
    private JdbcClient jdbc;

    private RoomFixtures fixtures;

    @BeforeEach
    void freshRooms() {
        fixtures = new RoomFixtures(jdbc);
        fixtures.clearRooms();
    }

    private PublicRoomPaging firstPage() {
        return PublicRoomPaging.of(0, 50);
    }

    private List<UUID> listedIds() {
        return publicRooms.list(firstPage()).items().stream().map(PublicRoomSummary::roomId).toList();
    }

    // ---- preview of one room ----

    @Test
    void thePreviewShowsOnlyWhatIsAllowed() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).selection("kkphim", "movie-1", "ep-2").createdAgo("10 minutes").insert();
        fixtures.member(roomId, host, "CONNECTED", null);
        fixtures.member(roomId, fixtures.user("Lan"), "CONNECTED", null);
        fixtures.member(roomId, fixtures.user("Tuan"), "DISCONNECTED", "20 seconds");

        PublicRoomSummary summary = publicRooms.preview(roomId);

        assertThat(summary.roomId()).isEqualTo(roomId);
        assertThat(summary.hostDisplayName()).isEqualTo("Minh");
        assertThat(summary.selection()).isEqualTo(new MovieSelection("kkphim", "movie-1", "ep-2"));
        assertThat(summary.participantCount()).isEqualTo(3);
        assertThat(summary.capacity()).isEqualTo(6);
        assertThat(summary.available()).isTrue();
        assertThat(summary.createdAt()).isNotNull();
    }

    @Test
    void noMovieChosenMeansNoSelection() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.member(roomId, host, "CONNECTED", null);

        assertThat(publicRooms.preview(roomId).selection()).isNull();
    }

    // Only the slots that count for capacity are counted: connected members and reservations still held.
    @Test
    void theParticipantCountIsTheOccupiedSlots() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.member(roomId, host, "CONNECTED", null);
        fixtures.member(roomId, fixtures.user("a"), "DISCONNECTED", "20 seconds");
        fixtures.member(roomId, fixtures.user("b"), "DISCONNECTED", "-5 seconds");
        fixtures.member(roomId, fixtures.user("c"), "LEFT", null);
        fixtures.member(roomId, fixtures.user("d"), "REMOVED", null);
        fixtures.member(roomId, fixtures.user("e"), "EXPIRED", null);

        assertThat(publicRooms.preview(roomId).participantCount()).isEqualTo(2);
    }

    @Test
    void aFullRoomIsNotAvailable() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.member(roomId, host, "CONNECTED", null);
        for (int i = 0; i < 5; i++) {
            fixtures.member(roomId, fixtures.user("m" + i), "CONNECTED", null);
        }

        PublicRoomSummary summary = publicRooms.preview(roomId);

        assertThat(summary.participantCount()).isEqualTo(6);
        assertThat(summary.available()).isFalse();
    }

    // An unlisted room (nobody in it) can still be previewed and joined by its id.
    @Test
    void aRoomWithNobodyInItCanBePreviewedWithoutAHostName() {
        UUID roomId = fixtures.room("PUBLIC", null).insert();

        PublicRoomSummary summary = publicRooms.preview(roomId);

        assertThat(summary.participantCount()).isZero();
        assertThat(summary.hostDisplayName()).isNull();
        assertThat(summary.available()).isTrue();
    }

    // The Host's name only shows while they are a valid member: connected, or reserved within the grace (not yet cleaned up or not).
    @Test
    void aHostWithinTheGraceKeepsTheirName() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.member(roomId, host, "DISCONNECTED", "20 seconds");

        assertThat(publicRooms.preview(roomId).hostDisplayName()).isEqualTo("Minh");
    }

    @Test
    void aHostWhoseReservationRanOutDoesNotShowTheirName() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.member(roomId, host, "DISCONNECTED", "-5 seconds");
        fixtures.member(roomId, fixtures.user("Lan"), "CONNECTED", null);

        assertThat(publicRooms.preview(roomId).hostDisplayName()).isNull();
    }

    @Test
    void aHostWhoLeftDoesNotShowTheirName() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.member(roomId, host, "LEFT", null);
        fixtures.member(roomId, fixtures.user("Lan"), "CONNECTED", null);

        assertThat(publicRooms.preview(roomId).hostDisplayName()).isNull();
    }

    @Test
    void aPrivateRoomIsNotFound() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.member(roomId, host, "CONNECTED", null);

        assertThatThrownBy(() -> publicRooms.preview(roomId)).isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> publicRooms.preview(UUID.randomUUID())).isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    void anEndedRoomIsGone() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).ended().insert();

        assertThatThrownBy(() -> publicRooms.preview(roomId)).isInstanceOf(RoomEndedException.class);
    }

    // Past its four hours, or empty for more than 15 minutes, though nobody has ended it yet: gone all the same, and the preview
    // does not write the ENDED (that is for the next locked operation or the sweeper).
    @Test
    void aRoomPastADeadlineIsGoneButNotMarkedEnded() {
        UUID host = fixtures.user("Minh");
        UUID pastLifetime = fixtures.room("PUBLIC", host).createdAgo("5 hours").expiresIn("-1 hour").insert();
        UUID emptyTooLong = fixtures.room("PUBLIC", host).emptyAgo("20 minutes").insert();

        assertThatThrownBy(() -> publicRooms.preview(pastLifetime)).isInstanceOf(RoomEndedException.class);
        assertThatThrownBy(() -> publicRooms.preview(emptyTooLong)).isInstanceOf(RoomEndedException.class);

        assertThat(jdbc.sql("SELECT count(*) FROM watch_rooms WHERE status = 'ACTIVE'").query(Integer.class).single())
                .isEqualTo(2);
    }

    // A room empty for less than 15 minutes can still be recovered, so it is shown.
    @Test
    void aRoomEmptyForAShortWhileIsStillThere() {
        UUID roomId = fixtures.room("PUBLIC", null).emptyAgo("5 minutes").insert();

        assertThat(publicRooms.preview(roomId).roomId()).isEqualTo(roomId);
    }

    // ---- the list ----

    // One room of each kind that must not be listed, and one that must: only that one appears.
    @Test
    void onlyActivePublicRoomsWithinTheirDeadlinesAndWithSomebodyInThemAreListed() {
        UUID host = fixtures.user("Minh");
        UUID listed = fixtures.room("PUBLIC", host).insert();
        fixtures.member(listed, host, "CONNECTED", null);

        UUID privateRoom = fixtures.room("PRIVATE", host).insert();
        fixtures.member(privateRoom, host, "CONNECTED", null);
        UUID ended = fixtures.room("PUBLIC", host).ended().insert();
        fixtures.member(ended, host, "CONNECTED", null);
        UUID pastLifetime = fixtures.room("PUBLIC", host).createdAgo("5 hours").expiresIn("-1 hour").insert();
        fixtures.member(pastLifetime, host, "CONNECTED", null);
        // Empty for 20 minutes (nobody connected), though somebody has just reserved a seat with REST Join: over the 15 minutes
        // all the same, so not listed. Without this reservation it would be excluded for having nobody in it, and prove nothing.
        UUID emptyTooLong = fixtures.room("PUBLIC", host).emptyAgo("20 minutes").insert();
        fixtures.member(emptyTooLong, fixtures.user("z"), "DISCONNECTED", "20 seconds");
        fixtures.room("PUBLIC", host).insert(); // nobody in it
        UUID onlyExpired = fixtures.room("PUBLIC", host).insert();
        fixtures.member(onlyExpired, fixtures.user("x"), "DISCONNECTED", "-5 seconds");
        fixtures.member(onlyExpired, fixtures.user("y"), "LEFT", null);

        assertThat(listedIds()).containsExactly(listed);
    }

    // A reservation still held counts as somebody: the room is worth listing while they can come back.
    @Test
    void aRoomWithOnlyAHeldReservationIsListed() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.member(roomId, host, "DISCONNECTED", "20 seconds");

        assertThat(listedIds()).containsExactly(roomId);
    }

    @Test
    void theNewestRoomComesFirst() {
        UUID host = fixtures.user("Minh");
        UUID oldest = fixtures.room("PUBLIC", host).createdAgo("3 hours").insert();
        UUID newest = fixtures.room("PUBLIC", host).createdAgo("1 minute").insert();
        UUID middle = fixtures.room("PUBLIC", host).createdAgo("30 minutes").insert();
        for (UUID roomId : List.of(oldest, newest, middle)) {
            fixtures.member(roomId, host, "CONNECTED", null);
        }

        assertThat(listedIds()).containsExactly(newest, middle, oldest);
    }

    @Test
    void theListIsPagedAndSaysWhetherThereIsMore() {
        UUID host = fixtures.user("Minh");
        for (int i = 0; i < 5; i++) {
            UUID roomId = fixtures.room("PUBLIC", host).createdAgo((i + 1) + " minutes").insert();
            fixtures.member(roomId, host, "CONNECTED", null);
        }

        PublicRoomPage first = publicRooms.list(PublicRoomPaging.of(0, 2));
        PublicRoomPage last = publicRooms.list(PublicRoomPaging.of(2, 2));
        PublicRoomPage beyond = publicRooms.list(PublicRoomPaging.of(3, 2));

        assertThat(first.items()).hasSize(2);
        assertThat(first.page()).isZero();
        assertThat(first.size()).isEqualTo(2);
        assertThat(first.hasNext()).isTrue();
        assertThat(last.items()).hasSize(1);
        assertThat(last.hasNext()).isFalse();
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.hasNext()).isFalse();
    }

    @Test
    void theListIsEmptyWhenThereAreNoRooms() {
        PublicRoomPage page = publicRooms.list(firstPage());

        assertThat(page.items()).isEmpty();
        assertThat(page.hasNext()).isFalse();
    }

    // The same room is described the same way in the list and in the preview.
    @Test
    void aListedRoomIsDescribedAsInThePreview() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).selection("kkphim", "movie-1", null).insert();
        fixtures.member(roomId, host, "CONNECTED", null);
        fixtures.member(roomId, fixtures.user("Lan"), "DISCONNECTED", "20 seconds");

        assertThat(publicRooms.list(firstPage()).items()).containsExactly(publicRooms.preview(roomId));
    }

}

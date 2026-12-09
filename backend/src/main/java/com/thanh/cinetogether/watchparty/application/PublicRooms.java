package com.thanh.cinetogether.watchparty.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.room.EndReason;
import com.thanh.cinetogether.watchparty.domain.room.PublicRoomPaging;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.persistence.PublicRoomQueries;
import com.thanh.cinetogether.watchparty.persistence.PublicRoomRow;

/**
 * What a visitor may see of the PUBLIC rooms (api.md §2.4). It only reads: no room lock, and nothing is written, so a room past a
 * deadline is reported as gone but is left for the next locked operation (or the sweeper) to save as ENDED.
 */
@Service
public class PublicRooms {

    private final PublicRoomQueries queries;
    private final RoomPolicy policy;
    private final Clock clock;

    PublicRooms(PublicRoomQueries queries, RoomPolicy policy, Clock clock) {
        this.queries = queries;
        this.policy = policy;
        this.clock = clock;
    }

    // One PUBLIC room, listed or not. A PRIVATE room and an unknown id are the same answer: not found.
    public PublicRoomSummary preview(UUID roomId) {
        Instant now = Instant.now(clock);
        PublicRoomRow row = queries.findPublic(roomId, now).orElseThrow(RoomNotFoundException::new);
        if ("ENDED".equals(row.status())) {
            throw new RoomEndedException(EndReason.valueOf(row.endReason()));
        }
        // ACTIVE in the table, but already past a deadline: gone for the visitor, as the frame would find it when locking.
        policy.expiredReason(row.expiresAt(), row.emptySince(), now).ifPresent(reason -> {
            throw new RoomEndedException(reason);
        });
        return summary(row);
    }

    // The rooms worth joining, newest first. One more row than the page is read to know whether there is a next page.
    public PublicRoomPage list(PublicRoomPaging paging) {
        Instant now = Instant.now(clock);
        Instant emptyCutoff = now.minus(policy.emptyTimeout());
        List<PublicRoomRow> rows = queries.listJoinable(now, emptyCutoff, paging.size() + 1, (long) paging.page() * paging.size());
        boolean hasNext = rows.size() > paging.size();
        List<PublicRoomSummary> items = rows.stream().limit(paging.size()).map(this::summary).toList();
        return new PublicRoomPage(items, paging.page(), paging.size(), hasNext);
    }

    private PublicRoomSummary summary(PublicRoomRow row) {
        MovieSelection selection = row.movieId() == null ? null
                : new MovieSelection(row.providerKey(), row.movieId(), row.episodeId());
        return new PublicRoomSummary(row.roomId(), row.hostDisplayName(), selection, row.participantCount(), policy.capacity(),
                row.participantCount() < policy.capacity(), row.createdAt());
    }

}

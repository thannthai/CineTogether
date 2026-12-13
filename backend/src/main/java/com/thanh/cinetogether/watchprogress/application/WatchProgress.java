package com.thanh.cinetogether.watchprogress.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.thanh.cinetogether.watchprogress.domain.ProgressInput;
import com.thanh.cinetogether.watchprogress.domain.ProgressRules;
import com.thanh.cinetogether.watchprogress.persistence.ProgressRows;
import com.thanh.cinetogether.watchprogress.persistence.SavedProgress;

/** Continue watching (FR-MOV-06): every operation is of one user, who is always the caller. */
@Service
public class WatchProgress {

    public enum Outcome {
        SAVED,
        /** Too early to be worth remembering: nothing changed. */
        IGNORED,
        /** Watched to the end: the entry was removed. */
        FINISHED
    }

    private final ProgressRows rows;
    private final Clock clock;

    WatchProgress(ProgressRows rows, Clock clock) {
        this.rows = rows;
        this.clock = clock;
    }

    public Outcome save(UUID userId, ProgressInput input) {
        return switch (ProgressRules.decide(input.positionMs(), input.durationMs())) {
            case IGNORE -> Outcome.IGNORED;
            case SAVE -> {
                rows.upsert(userId, input, Instant.now(clock));
                yield Outcome.SAVED;
            }
            case FINISHED -> {
                rows.delete(userId, input.providerKey(), input.movieId());
                yield Outcome.FINISHED;
            }
        };
    }

    public List<SavedProgress> list(UUID userId, int limit) {
        return rows.list(userId, ProgressRules.validatedLimit(limit));
    }

    public SavedProgress get(UUID userId, String providerKey, String movieId) {
        return rows.find(userId, providerKey, movieId).orElseThrow(ProgressNotFoundException::new);
    }

    // Removing what is not there is fine: the wish of the caller is met either way.
    public void remove(UUID userId, String providerKey, String movieId) {
        rows.delete(userId, providerKey, movieId);
    }

}

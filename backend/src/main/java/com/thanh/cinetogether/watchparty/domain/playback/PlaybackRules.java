package com.thanh.cinetogether.watchparty.domain.playback;

import java.time.Instant;

/** How a Host command changes the shared playback (watch-party.md §6.2). Pure: the new state is returned, nothing is saved here. */
public final class PlaybackRules {

    private PlaybackRules() {
    }

    // Every accepted command re-anchors the position at {@code now} and raises the version by exactly one. A command made against another
    // version is refused first, so a late command can never replace a newer state.
    public static PlaybackState apply(PlaybackState current, PlaybackCommand command, Instant now) {
        if (command.expectedVersion() != current.version()) {
            throw new StalePlaybackVersionException(current.version());
        }
        long version = current.version() + 1;
        return switch (command.action()) {
            // Changing the content starts again, paused at the beginning.
            case SELECT -> {
                if (command.selection() == null) {
                    throw new InvalidPlaybackCommandException("SELECT needs a selection.");
                }
                yield new PlaybackState(command.selection(), PlaybackStatus.PAUSED, 0, now, version);
            }
            case PLAY -> {
                requireSelection(current);
                yield new PlaybackState(current.selection(), PlaybackStatus.PLAYING, current.expectedPositionMs(now), now, version);
            }
            // The position is worked out as of now, so pausing keeps the place the playback had reached.
            case PAUSE -> new PlaybackState(current.selection(), PlaybackStatus.PAUSED, current.expectedPositionMs(now), now, version);
            case SEEK -> {
                requireSelection(current);
                if (command.positionMs() == null || command.positionMs() < 0) {
                    throw new InvalidPlaybackCommandException("SEEK needs a position of zero or more.");
                }
                if (command.positionMs() > PlaybackState.MAX_POSITION_MS) {
                    throw new InvalidPlaybackCommandException("SEEK position is too far.");
                }
                yield new PlaybackState(current.selection(), current.status(), command.positionMs(), now, version);
            }
        };
    }

    // The table does not allow PLAYING without a movie, and there is nothing to play or seek in before one is chosen.
    private static void requireSelection(PlaybackState current) {
        if (current.selection() == null) {
            throw new InvalidPlaybackCommandException("Choose a movie first.");
        }
    }

}

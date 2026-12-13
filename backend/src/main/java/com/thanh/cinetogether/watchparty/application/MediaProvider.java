package com.thanh.cinetogether.watchparty.application;

import java.util.UUID;

/**
 * The media server that carries the camera and microphone of a room (LiveKit). The room's call is named after the room id and a person
 * in it is named after their user id, so the application never keeps media state of its own. Calls to it never run inside a database
 * transaction (CLAUDE.md).
 */
public interface MediaProvider {

    /** False when no media server is set up (no address or no keys): nobody can join a call then. */
    boolean configured();

    /** A token for this user to join the call of this room, as a person who may send a camera and a microphone only. Made locally, no call is made. */
    MediaAccess accessFor(UUID roomId, UUID userId, String displayName);

    /** Takes a person out of the call now (they left or were removed). Best effort: a person who is not in the call is not an error. */
    void removeParticipant(UUID roomId, UUID userId);

    /** Ends the call of a room and sends everybody out of it. Best effort. */
    void closeRoom(UUID roomId);

}

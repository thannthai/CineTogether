package com.thanh.cinetogether.watchparty.domain.chat;

/** The text of a chat message is not acceptable (empty, too long, or with characters that cannot be stored). */
public class InvalidChatMessageException extends RuntimeException {

    public InvalidChatMessageException(String message) {
        super(message);
    }

}

package com.thanh.cinetogether.watchparty.domain.chat;

/** The rule for the text of a chat message (FR-CHAT-06, database.md §3.5). The text is plain: it is stored as sent, and never read as markup. */
public final class ChatContent {

    public static final int MAX_LENGTH = 1000;

    private ChatContent() {
    }

    // Returns what is stored: the text without the spaces around it. A bad message is refused, not repaired.
    public static String validated(String content) {
        if (content == null) {
            throw new InvalidChatMessageException("The message is required.");
        }
        String text = content.strip();
        boolean hasVisibleCharacter = false;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            int type = Character.getType(codePoint);
            // A line break is the only control character a message needs. A NUL cannot be stored in PostgreSQL at all.
            if ((type == Character.CONTROL && codePoint != '\n') || type == Character.SURROGATE) {
                throw new InvalidChatMessageException("The message has a character that is not allowed.");
            }
            if (!Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint)) {
                hasVisibleCharacter = true;
            }
        }
        if (!hasVisibleCharacter) {
            throw new InvalidChatMessageException("The message must not be empty.");
        }
        // VARCHAR(1000) counts characters, not UTF-16 units.
        if (text.codePointCount(0, text.length()) > MAX_LENGTH) {
            throw new InvalidChatMessageException("The message must be at most " + MAX_LENGTH + " characters.");
        }
        return text;
    }

}

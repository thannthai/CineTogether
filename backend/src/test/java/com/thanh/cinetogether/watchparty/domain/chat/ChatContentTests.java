package com.thanh.cinetogether.watchparty.domain.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

// What a chat message may say (FR-CHAT-06, database.md §3.5): plain text, not blank, at most 1000 characters. The database repeats the first
// two as a CHECK and a column size, but a bad message must be refused with a clear error, not by a failed insert.
class ChatContentTests {

    @Test
    void anOrdinaryMessageIsKeptAsItIs() {
        assertThat(ChatContent.validated("Xin chào mọi người!")).isEqualTo("Xin chào mọi người!");
    }

    @Test
    void spacesAroundTheMessageAreRemoved() {
        assertThat(ChatContent.validated("  hello \n")).isEqualTo("hello");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "   ", "\n", " \t\r\n ", " ", " "})
    void aMessageWithNothingToReadIsRefused(String content) {
        assertThatThrownBy(() -> ChatContent.validated(content)).isInstanceOf(InvalidChatMessageException.class);
    }

    @Test
    void aLineBreakInsideAMessageIsAllowed() {
        assertThat(ChatContent.validated("one\ntwo")).isEqualTo("one\ntwo");
    }

    // PostgreSQL cannot store a NUL character: letting it through would be a crash, not a refusal.
    @ParameterizedTest
    @ValueSource(strings = {"a\u0000b", "a\tb", "a\rb", "a\u001Bb", "a\u007Fb", "a\u0085b"})
    void controlCharactersOtherThanALineBreakAreRefused(String content) {
        assertThatThrownBy(() -> ChatContent.validated(content)).isInstanceOf(InvalidChatMessageException.class);
    }

    @Test
    void aLoneSurrogateIsRefused() {
        assertThatThrownBy(() -> ChatContent.validated("a\uD800b")).isInstanceOf(InvalidChatMessageException.class);
    }

    @Test
    void theLimitIsOneThousandCharacters() {
        assertThat(ChatContent.validated("a".repeat(1000))).hasSize(1000);
        assertThatThrownBy(() -> ChatContent.validated("a".repeat(1001))).isInstanceOf(InvalidChatMessageException.class);
    }

    // VARCHAR(1000) counts characters: an emoji is two UTF-16 units but one character.
    @Test
    void anEmojiCountsAsOneCharacter() {
        String thousandEmoji = "😀".repeat(1000);

        assertThat(ChatContent.validated(thousandEmoji)).isEqualTo(thousandEmoji);
        assertThatThrownBy(() -> ChatContent.validated(thousandEmoji + "😀")).isInstanceOf(InvalidChatMessageException.class);
    }

    // The length is that of what is kept: spaces that will be removed do not count.
    @Test
    void theLimitIsAppliedAfterTheSpacesAreRemoved() {
        assertThat(ChatContent.validated("  " + "a".repeat(1000) + "  ")).hasSize(1000);
    }

}

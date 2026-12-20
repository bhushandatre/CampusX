package com.campusx.messaging;

import com.campusx.common.ApiException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationIdTest {

    @Test
    void sameIdWhoeverWritesFirst() {
        assertThat(ConversationId.of(7, 42, 3).toString()).isEqualTo("7#3#42");
        assertThat(ConversationId.of(7, 3, 42)).isEqualTo(ConversationId.of(7, 42, 3));
    }

    @Test
    void parseAndParticipants() {
        ConversationId id = ConversationId.parse("7#3#42");
        assertThat(id.hasParticipant(3)).isTrue();
        assertThat(id.hasParticipant(42)).isTrue();
        assertThat(id.hasParticipant(5)).isFalse();
        assertThat(id.otherThan(3)).isEqualTo(42);
        assertThatThrownBy(() -> ConversationId.parse("7#x")).isInstanceOf(ApiException.class);
    }
}

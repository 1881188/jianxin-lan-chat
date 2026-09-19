package com.team.chat.common.model;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class PersistenceModelTest {
    @Test
    void messageRequiresExactlyOneTarget() {
        assertDoesNotThrow(() -> new MessageRecord(
                "m1", "alice", "bob", null, "PRIVATE_CHAT", "hello", 1, false));
        assertThrows(IllegalArgumentException.class, () -> new MessageRecord(
                "m2", "alice", null, null, "PRIVATE_CHAT", "hello", 1, false));
        assertThrows(IllegalArgumentException.class, () -> new MessageRecord(
                "m3", "alice", "bob", 1L, "PRIVATE_CHAT", "hello", 1, false));
    }
}

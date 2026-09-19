package com.team.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.team.chat.common.model.PrivateMessage;
import com.team.chat.repository.memory.MemoryMessageRepository;
import org.junit.jupiter.api.Test;

class MessageServiceTest {
    @Test
    void savesAuthenticatedPrivateMessageFields() throws Exception {
        MemoryMessageRepository repository = new MemoryMessageRepository();
        MessageService service = new MessageService(repository);
        PrivateMessage message = new PrivateMessage("alice", "bob", "hello");

        service.savePrivate(message);

        var saved = repository.findById(message.getMessageId()).orElseThrow();
        assertEquals("alice", saved.sender());
        assertEquals("bob", saved.receiver());
        assertEquals("PRIVATE_CHAT", saved.type());
        assertEquals("hello", saved.content());
    }

    @Test
    void rejectsBlankPrivateMessages() {
        MessageService service = new MessageService(new MemoryMessageRepository());
        assertThrows(IllegalArgumentException.class,
                () -> service.savePrivate(new PrivateMessage("alice", "bob", "  ")));
    }
}

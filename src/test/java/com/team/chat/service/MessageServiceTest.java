package com.team.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.team.chat.common.model.PrivateMessage;
import com.team.chat.common.model.GroupMessage;
import com.team.chat.common.protocol.ProtocolConstants;
import com.team.chat.repository.memory.MemoryMessageRepository;
import java.util.UUID;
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

    @Test
    void neverTrustsClientSuppliedDeliveryStatus() throws Exception {
        MemoryMessageRepository repository = new MemoryMessageRepository();
        MessageService service = new MessageService(repository);
        PrivateMessage forgedDelivered = new PrivateMessage(
                UUID.randomUUID().toString(), "alice", "bob", "hello",
                System.currentTimeMillis(), ProtocolConstants.PROTOCOL_VERSION, "DELIVERED");

        service.savePrivate(forgedDelivered);

        assertFalse(repository.findById(forgedDelivered.getMessageId()).orElseThrow().delivered());
    }

    @Test
    void savesGroupMessagesWithoutPretendingAllMembersReceivedThem() throws Exception {
        MemoryMessageRepository repository = new MemoryMessageRepository();
        MessageService service = new MessageService(repository);
        GroupMessage message = new GroupMessage("alice", 7, "hello group");

        service.saveGroup(message);

        var saved = repository.findById(message.getMessageId()).orElseThrow();
        assertEquals(7L, saved.groupId());
        assertFalse(saved.delivered());
    }
}

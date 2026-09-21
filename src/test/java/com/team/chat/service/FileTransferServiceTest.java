package com.team.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.FileMessage;
import com.team.chat.common.protocol.FileTransferStatus;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.common.protocol.ProtocolConstants;
import com.team.chat.repository.memory.MemoryMessageRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FileTransferServiceTest {
    @Test
    void atomicallyCreatesMetadataAndUsesExpectedStatusTransitions() throws Exception {
        MemoryMessageRepository repository = new MemoryMessageRepository();
        FileTransferService service = new FileTransferService(repository);
        FileMessage request = request(UUID.randomUUID().toString(), UUID.randomUUID().toString());

        service.create(request);

        var message = repository.findById(request.getMessageId()).orElseThrow();
        var file = service.findTransfer(request.getTransferId()).orElseThrow();
        assertEquals(MessageType.FILE_REQUEST.name(), message.type());
        assertEquals(request.getFileName(), message.content());
        assertEquals(FileTransferStatus.REQUESTED.name(), file.status());
        assertEquals("data/files/" + request.getTransferId() + "/report.txt",
                file.storagePath());
        assertTrue(service.transition(request.getTransferId(),
                FileTransferStatus.REQUESTED, FileTransferStatus.TRANSFERRING));
        assertFalse(service.transition(request.getTransferId(),
                FileTransferStatus.REQUESTED, FileTransferStatus.REJECTED));
        assertThrows(IllegalArgumentException.class, () -> service.transition(
                request.getTransferId(), FileTransferStatus.TRANSFERRING,
                FileTransferStatus.COMPLETED));
        assertEquals(1, service.failIncompleteTransfers());
        assertEquals(FileTransferStatus.FAILED.name(),
                service.findTransfer(request.getTransferId()).orElseThrow().status());
    }

    @Test
    void duplicateTransferDoesNotLeaveAnExtraMessage() throws Exception {
        MemoryMessageRepository repository = new MemoryMessageRepository();
        FileTransferService service = new FileTransferService(repository);
        String transferId = UUID.randomUUID().toString();
        FileMessage first = request(UUID.randomUUID().toString(), transferId);
        FileMessage duplicate = request(UUID.randomUUID().toString(), transferId);
        service.create(first);

        assertThrows(DatabaseOperationException.class, () -> service.create(duplicate));

        assertTrue(repository.findById(first.getMessageId()).isPresent());
        assertTrue(repository.findById(duplicate.getMessageId()).isEmpty());
        assertEquals(first.getMessageId(),
                service.findTransfer(transferId).orElseThrow().messageId());
    }

    private static FileMessage request(String messageId, String transferId) {
        return new FileMessage(
                messageId, MessageType.FILE_REQUEST, "alice", 123,
                ProtocolConstants.PROTOCOL_VERSION, "bob", transferId,
                "report.txt", 3, "a".repeat(64), 0, new byte[0]);
    }
}

package com.team.chat.repository.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.FileMessage;
import com.team.chat.common.model.User;
import com.team.chat.common.protocol.FileTransferStatus;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.common.protocol.ProtocolConstants;
import com.team.chat.database.DatabaseManager;
import com.team.chat.database.SchemaInitializer;
import com.team.chat.service.FileTransferService;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcFileTransferPersistenceTest {
    @TempDir Path directory;
    private JdbcMessageRepository repository;
    private FileTransferService service;

    @BeforeEach
    void setUp() throws Exception {
        DatabaseManager database = new DatabaseManager(directory.resolve("file-transfer.db"));
        new SchemaInitializer(database, Path.of("sql", "init.sql")).initialize();
        JdbcUserRepository users = new JdbcUserRepository(database);
        users.save(new User(null, "alice", "hash", "salt", "Alice", 1));
        users.save(new User(null, "bob", "hash", "salt", "Bob", 2));
        repository = new JdbcMessageRepository(database);
        service = new FileTransferService(repository);
    }

    @Test
    void rollsBackMessageWhenTransferIdIsReused() throws Exception {
        String transferId = UUID.randomUUID().toString();
        FileMessage first = request(UUID.randomUUID().toString(), transferId, "first.txt");
        FileMessage duplicate = request(UUID.randomUUID().toString(), transferId, "second.txt");
        service.create(first);

        assertThrows(DatabaseOperationException.class, () -> service.create(duplicate));

        assertTrue(repository.findById(first.getMessageId()).isPresent());
        assertTrue(repository.findById(duplicate.getMessageId()).isEmpty());
        assertEquals(first.getMessageId(),
                service.findTransfer(transferId).orElseThrow().messageId());
    }

    @Test
    void compareAndSetAllowsOnlyOneConcurrentTerminalState() throws Exception {
        FileMessage request = request(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(), "race.txt");
        service.create(request);
        assertTrue(service.transition(request.getTransferId(),
                FileTransferStatus.REQUESTED, FileTransferStatus.TRANSFERRING));
        assertTrue(service.transition(request.getTransferId(),
                FileTransferStatus.TRANSFERRING, FileTransferStatus.VERIFYING));
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var completed = executor.submit(() -> {
                start.await();
                return service.transition(request.getTransferId(),
                        FileTransferStatus.VERIFYING, FileTransferStatus.COMPLETED);
            });
            var failed = executor.submit(() -> {
                start.await();
                return service.transition(request.getTransferId(),
                        FileTransferStatus.VERIFYING, FileTransferStatus.FAILED);
            });
            start.countDown();
            assertTrue(completed.get() ^ failed.get());
        } finally {
            executor.shutdownNow();
        }
        assertTrue(service.findTransfer(request.getTransferId()).orElseThrow().status()
                .matches("COMPLETED|FAILED"));
    }

    @Test
    void restartCleanupFailsOnlyIncompleteRows() throws Exception {
        FileMessage requested = create("requested.txt");
        FileMessage transferring = create("transferring.txt");
        FileMessage verifying = create("verifying.txt");
        FileMessage completed = create("completed.txt");
        service.transition(transferring.getTransferId(),
                FileTransferStatus.REQUESTED, FileTransferStatus.TRANSFERRING);
        service.transition(verifying.getTransferId(),
                FileTransferStatus.REQUESTED, FileTransferStatus.TRANSFERRING);
        service.transition(verifying.getTransferId(),
                FileTransferStatus.TRANSFERRING, FileTransferStatus.VERIFYING);
        service.transition(completed.getTransferId(),
                FileTransferStatus.REQUESTED, FileTransferStatus.TRANSFERRING);
        service.transition(completed.getTransferId(),
                FileTransferStatus.TRANSFERRING, FileTransferStatus.VERIFYING);
        service.transition(completed.getTransferId(),
                FileTransferStatus.VERIFYING, FileTransferStatus.COMPLETED);

        assertEquals(3, service.failIncompleteTransfers());
        assertEquals(0, service.failIncompleteTransfers());
        assertEquals(FileTransferStatus.FAILED.name(),
                service.findTransfer(requested.getTransferId()).orElseThrow().status());
        assertEquals(FileTransferStatus.FAILED.name(),
                service.findTransfer(transferring.getTransferId()).orElseThrow().status());
        assertEquals(FileTransferStatus.FAILED.name(),
                service.findTransfer(verifying.getTransferId()).orElseThrow().status());
        assertEquals(FileTransferStatus.COMPLETED.name(),
                service.findTransfer(completed.getTransferId()).orElseThrow().status());
    }

    private FileMessage create(String fileName) throws DatabaseOperationException {
        FileMessage request = request(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(), fileName);
        service.create(request);
        return request;
    }

    private static FileMessage request(String messageId, String transferId, String fileName) {
        return new FileMessage(
                messageId, MessageType.FILE_REQUEST, "alice", 123,
                ProtocolConstants.PROTOCOL_VERSION, "bob", transferId,
                fileName, 3, "b".repeat(64), 0, new byte[0]);
    }
}

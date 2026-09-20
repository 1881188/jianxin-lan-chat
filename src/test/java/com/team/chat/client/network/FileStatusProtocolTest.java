package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FileStatusProtocolTest {
    @Test void statusSurvivesClientFilterAndValidation() throws Exception {
        var original = new FileStatusMessage(UUID.randomUUID().toString(), "alice", "bob",
                FileTransferStatus.VERIFYING, ErrorCode.OK, "verifying");
        var bytes = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(bytes)) { out.writeObject(original); }
        try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            in.setObjectInputFilter(IncomingMessages::filter);
            var result = (FileStatusMessage) IncomingMessages.validate(in.readObject());
            assertEquals(original.getTransferId(), result.getTransferId());
            assertEquals(FileTransferStatus.VERIFYING, result.getStatus());
        }
    }
    @Test void abortIsNotAServerNotification() {
        assertThrows(IOException.class, () -> IncomingMessages.validate(
                new FileAbortMessage("alice", UUID.randomUUID().toString(), "cancelled")));
    }
}

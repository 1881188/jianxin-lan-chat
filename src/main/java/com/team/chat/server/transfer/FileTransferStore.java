package com.team.chat.server.transfer;

import com.team.chat.common.model.FileMessage;
import com.team.chat.common.protocol.FileTransferStatus;

/** Adapter contract for B's transactional service. No file contents are stored here. */
public interface FileTransferStore {
    /** Atomically insert the request message and file record; reject reused transfer IDs. */
    void create(FileMessage authenticatedRequest) throws Exception;
    /** Compare-and-set persisted state; false means conflict, never silently overwrite. */
    boolean transition(String transferId, FileTransferStatus expected, FileTransferStatus next) throws Exception;
}

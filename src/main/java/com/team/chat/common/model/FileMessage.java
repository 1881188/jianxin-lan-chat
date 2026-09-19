package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.io.Serial;
import java.util.*;

public final class FileMessage extends ChatMessage {
    @Serial private static final long serialVersionUID = 1L;
    private final String receiver;
    private final String transferId;
    private final String fileName;
    private final long fileSize;
    private final String fileHash;
    private final int chunkIndex;
    private final byte[] data;

    /** Metadata and state-machine semantics will be finalized before stage 4. */
    public FileMessage(MessageType type, String sender, String receiver, String transferId,
                       String fileName, long fileSize, String fileHash, int chunkIndex, byte[] data) {
        super(type, sender);
        if (!EnumSet.of(MessageType.FILE_REQUEST, MessageType.FILE_ACCEPT, MessageType.FILE_REJECT,
                MessageType.FILE_DATA, MessageType.FILE_COMPLETE).contains(type)) {
            throw new IllegalArgumentException("Not a file message type");
        }
        UUID.fromString(Objects.requireNonNull(transferId, "transferId"));
        if (fileSize < 0 || chunkIndex < 0) throw new IllegalArgumentException("Negative file size or index");
        Objects.requireNonNull(data, "data");
        if (data.length > ProtocolConstants.FILE_CHUNK_SIZE) {
            throw new IllegalArgumentException("File chunk exceeds 32 KiB");
        }
        this.receiver = Objects.requireNonNull(receiver, "receiver");
        this.transferId = transferId;
        this.fileName = Objects.requireNonNull(fileName, "fileName");
        this.fileSize = fileSize;
        this.fileHash = Objects.requireNonNull(fileHash, "fileHash");
        this.chunkIndex = chunkIndex;
        this.data = data.clone();
    }

    public String getReceiver() { return receiver; }
    public String getTransferId() { return transferId; }
    public String getFileName() { return fileName; }
    public long getFileSize() { return fileSize; }
    public String getFileHash() { return fileHash; }
    public int getChunkIndex() { return chunkIndex; }
    public byte[] getData() { return data.clone(); }

}

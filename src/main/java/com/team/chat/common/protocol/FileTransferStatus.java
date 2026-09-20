package com.team.chat.common.protocol;

public enum FileTransferStatus {
    REQUESTED, TRANSFERRING, VERIFYING, COMPLETED, REJECTED, FAILED;
    public boolean isTerminal() { return this == COMPLETED || this == REJECTED || this == FAILED; }
}

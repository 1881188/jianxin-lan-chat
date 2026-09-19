package com.team.chat.common.exception;

import java.io.Serial;

public class FileTransferException extends ChatException {
    @Serial private static final long serialVersionUID = 1L;
    public FileTransferException(String message) { super(message); }
    public FileTransferException(String message, Throwable cause) { super(message, cause); }
}

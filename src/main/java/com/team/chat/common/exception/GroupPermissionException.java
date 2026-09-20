package com.team.chat.common.exception;

import java.io.Serial;

/** Indicates that a group is missing or the current user is not a member. */
public class GroupPermissionException extends ChatException {
    @Serial private static final long serialVersionUID = 1L;

    public GroupPermissionException(String message) {
        super(message);
    }
}

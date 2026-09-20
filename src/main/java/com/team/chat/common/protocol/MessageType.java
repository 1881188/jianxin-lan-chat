package com.team.chat.common.protocol;

/** Shared v1 wire message types; do not duplicate in other modules. */
public enum MessageType {
    REGISTER, REGISTER_RESULT, LOGIN, LOGIN_RESULT, ONLINE_USERS,
    PRIVATE_CHAT, GROUP_CHAT, FILE_REQUEST, FILE_ACCEPT, FILE_REJECT,
    FILE_DATA, FILE_COMPLETE, HEARTBEAT, LOGOUT, ERROR, HISTORY_REQUEST, HISTORY_RESULT, FILE_STATUS, FILE_ABORT
}

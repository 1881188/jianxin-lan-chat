package com.team.chat.common.protocol;

public final class ProtocolConstants {
    public static final int PROTOCOL_VERSION = 1;
    public static final int TCP_PORT = 5050;
    public static final int UDP_PORT = 5051;
    public static final int HEARTBEAT_INTERVAL_MILLIS = 15_000;
    public static final int INACTIVITY_TIMEOUT_MILLIS = 60_000;
    public static final int HEARTBEAT_SCAN_MILLIS = 5_000;
    public static final int FILE_CHUNK_SIZE = 32 * 1024;
    public static final String DISCOVERY_REQUEST = "CHAT_DISCOVER_V1";
    public static final String DISCOVERY_RESPONSE_PREFIX = "CHAT_SERVER_V1";
    public static final String SERVER_SENDER = "SERVER";

    private ProtocolConstants() { }
}

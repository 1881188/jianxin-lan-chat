package com.team.chat.server;

import com.team.chat.common.protocol.ProtocolConstants;

/** Stage 0 entry point: verifies the build only; no network or UI is started. */
public final class ServerMain {
    private ServerMain() { }
    public static void main(String[] args) {
        System.out.printf("ServerMain scaffold OK: protocol=%d, TCP=%d, UDP=%d%n",
                ProtocolConstants.PROTOCOL_VERSION, ProtocolConstants.TCP_PORT, ProtocolConstants.UDP_PORT);
        System.out.println("Stage 0 only: networking, authentication, persistence and Swing UI are not implemented.");
    }
}

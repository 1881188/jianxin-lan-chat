package com.team.chat.server;

import com.team.chat.common.exception.NetworkException;
import com.team.chat.common.model.SystemMessage;
import com.team.chat.common.protocol.*;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.net.InetAddress;

/** Starts the production server with SQLite-backed registration and authentication. */
public final class ServerMain {
    private ServerMain() { }

    public static void main(String[] args) throws Exception {
        if (args.length > 3) throw new IllegalArgumentException("Usage: ServerMain [bind-address [tcp-port [udp-port]]]");
        InetAddress address = args.length > 0 ? InetAddress.getByName(args[0]) : null;
        int tcpPort = args.length > 1 ? Integer.parseInt(args[1]) : ProtocolConstants.TCP_PORT;
        int udpPort = args.length > 2 ? Integer.parseInt(args[2]) : ProtocolConstants.UDP_PORT;
        var database = new com.team.chat.database.DatabaseManager();
        try (var server = ServerApplication.create(database, address, tcpPort, udpPort)) {
            System.out.println("SQLite initialized: " + database.databasePath());
            System.out.println("SQLite foreign_keys=ON (configured on every connection)");
            Thread hook = new Thread(server::close, "chat-shutdown");
            Runtime.getRuntime().addShutdownHook(hook);
            try {
                server.start();
                System.out.println("TCP listening on " + (address == null ? "0.0.0.0" : address.getHostAddress()) + ":" + server.tcpPort());
                System.out.println("UDP discovery listening on port " + server.udpPort());
                System.out.println("Handlers ready: REGISTER, LOGIN, RESUME_REQUEST, CONTACT_REQUEST, FRIEND_REQUEST, GROUP_REQUEST, PRIVATE_CHAT, GROUP_CHAT, DELIVERY_SYNC_REQUEST, DELIVERY_ACK, HISTORY_REQUEST, HISTORY_DAYS_REQUEST, FILE_REQUEST, FILE_ACCEPT, FILE_REJECT, FILE_DATA, FILE_COMPLETE, FILE_ABORT, HEARTBEAT, LOGOUT. Press Ctrl+C to stop.");
                System.out.println("Registration, login, persistent private/group chat, acknowledged offline delivery, history queries and verified file transfers are ready.");
                System.out.println("ATTACHMENT_REQUEST ready: stored private/group attachments, upload once and download later (10 MiB maximum).");
                System.out.println("FRIEND_REQUEST ready: offline invitations, recipient approval, friends-only private sends; existing contacts are not automatically friends.");
                System.out.println("RESUME_REQUEST ready: short-lived recovery tokens, automatic same-server reconnect; server restart or token expiry requires password login.");
                System.out.println("Fixed test group: register alice_test, bob_test, carol_test, then run FixedGroupSetupMain once to print the actual group ID.");
                server.awaitShutdown();
            } finally {
                server.close();
                if (!server.awaitTermination(15, java.util.concurrent.TimeUnit.SECONDS))
                    System.err.println("Server workers did not stop within 15 seconds");
                try { Runtime.getRuntime().removeShutdownHook(hook); }
                catch (IllegalStateException shuttingDown) { /* JVM is already running the hook. */ }
            }
        }
    }
}

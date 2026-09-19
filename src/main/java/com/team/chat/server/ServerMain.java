package com.team.chat.server;

import com.team.chat.common.exception.NetworkException;
import com.team.chat.common.model.SystemMessage;
import com.team.chat.common.protocol.*;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.net.InetAddress;

/** Starts transport only; member B's authentication/persistence services are not wired yet. */
public final class ServerMain {
    private ServerMain() { }

    public static void main(String[] args) throws Exception {
        if (args.length > 3) throw new IllegalArgumentException("Usage: ServerMain [bind-address [tcp-port [udp-port]]]");
        InetAddress address = args.length > 0 ? InetAddress.getByName(args[0]) : null;
        int tcpPort = args.length > 1 ? Integer.parseInt(args[1]) : ProtocolConstants.TCP_PORT;
        int udpPort = args.length > 2 ? Integer.parseInt(args[2]) : ProtocolConstants.UDP_PORT;
        var router = new MessageRouter();
        router.register(MessageType.HEARTBEAT, SystemMessage.class, (session, message) -> {
            try { session.send(new SystemMessage(MessageType.HEARTBEAT, ProtocolConstants.SERVER_SENDER)); }
            catch (IOException failure) { throw new NetworkException("Heartbeat response failed", failure); }
        });
        router.register(MessageType.LOGOUT, SystemMessage.class, (session, message) -> session.close());
        try (var server = new ChatServer(address, tcpPort, udpPort, 32, 5_000, router, new SessionManager())) {
            Thread hook = new Thread(server::close, "chat-shutdown");
            Runtime.getRuntime().addShutdownHook(hook);
            try {
                server.start();
                System.out.println("TCP listening on " + (address == null ? "0.0.0.0" : address.getHostAddress()) + ":" + server.tcpPort());
                System.out.println("UDP discovery listening on port " + server.udpPort());
                System.out.println("Handlers ready: HEARTBEAT, LOGOUT. Press Ctrl+C to stop.");
                System.out.println("Transport only: authentication, database and chat handlers are not implemented yet.");
                server.awaitShutdown();
            } finally {
                try { Runtime.getRuntime().removeShutdownHook(hook); }
                catch (IllegalStateException shuttingDown) { /* JVM is already running the hook. */ }
            }
        }
    }
}

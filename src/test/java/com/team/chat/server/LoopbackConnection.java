package com.team.chat.server;

import com.team.chat.server.network.ClientSession;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;

/** Real loopback sockets using OS-assigned ports; never touches the team's 5050 port. */
public final class LoopbackConnection implements AutoCloseable {
    public final ClientSession server;
    public final Socket accepted;
    private final Socket peer;
    private final ObjectOutputStream output;
    private final ObjectInputStream input;

    public LoopbackConnection() throws Exception {
        var executor = Executors.newSingleThreadExecutor();
        Socket client = null;
        Socket incoming = null;
        try (var listener = new ServerSocket(0, 10, InetAddress.getLoopbackAddress())) {
            client = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort());
            client.setSoTimeout(3_000);
            incoming = listener.accept();
            Socket serverSocket = incoming;
            Future<ClientSession> future = executor.submit(() -> new ClientSession(serverSocket));
            output = new ObjectOutputStream(client.getOutputStream());
            output.flush();
            input = new ObjectInputStream(client.getInputStream());
            server = future.get(5, TimeUnit.SECONDS);
            peer = client;
            accepted = incoming;
        } catch (Exception failure) {
            if (client != null) client.close();
            if (incoming != null) incoming.close();
            throw failure;
        } finally {
            executor.shutdownNow();
        }
    }

    public void write(Object value) throws IOException {
        output.writeObject(value);
        output.reset();
        output.flush();
    }

    public Object read() throws IOException, ClassNotFoundException { return input.readObject(); }
    public void disconnectPeer() throws IOException { peer.close(); }

    @Override public void close() throws IOException {
        server.close();
        peer.close();
    }
}

package com.team.chat.client.ui;

import com.team.chat.client.network.*;
import com.team.chat.client.file.FileTransferUpdate;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.common.exception.NetworkException;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import com.team.chat.server.transfer.*;
import java.awt.event.*;
import java.io.IOException;
import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.*;

/** Manual UI harness: loopback only, throwaway accounts/storage. Never the production entry point. */
public final class FileTransferPreview {
    public static void main(String[] args) throws Exception {
        SessionManager sessions = new SessionManager(); MessageRouter router = new MessageRouter();
        Map<String, FileTransferStatus> records = new ConcurrentHashMap<>();
        var coordinator = new FileTransferCoordinator(sessions, new FileTransferStore() {
            public void create(FileMessage m) { if (records.putIfAbsent(m.getTransferId(), FileTransferStatus.REQUESTED) != null) throw new IllegalStateException(); }
            public boolean transition(String id, FileTransferStatus expected, FileTransferStatus next) { return records.replace(id, expected, next); }
        }); coordinator.register(router);
        router.register(MessageType.LOGIN, LoginMessage.class, (session, m) -> {
            if (!List.of("alice_preview", "bob_preview").contains(m.getUsername())) throw new IllegalArgumentException();
            sessions.bind(m.getUsername(), session);
            try { session.send(new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "local preview")); }
            catch (IOException failure) { throw new NetworkException("preview", failure); }
        });
        var server = new ChatServer(InetAddress.getLoopbackAddress(), 0, 0, 4, 1000, router, sessions); server.start();
        var clients = new ArrayList<ChatClient>();
        var remainingWindows = new java.util.concurrent.atomic.AtomicInteger(2);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> { clients.forEach(ChatClient::close); coordinator.close(); server.close(); }));
        for (String name : List.of("alice_preview", "bob_preview")) {
            var client = new ChatClient(); clients.add(client); var ready = new CountDownLatch(1);
            SwingUtilities.invokeAndWait(() -> {
                ChatTheme.install(); var window = new FileTransferWindow(null, client, false);
                window.setTitle("紫笺 · 本机文件联调 · " + name); window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
                window.addWindowListener(new WindowAdapter() { public void windowClosed(WindowEvent e) { client.close(); if (remainingWindows.decrementAndGet() == 0) System.exit(0); } });
                client.addListener(new ClientEventListener() {
                    public void onConnectionStateChanged(ClientConnectionState s) { if (s == ClientConnectionState.CONNECTED) client.login(name, "local-test-only"); }
                    public void onLoginResult(ResultMessage r) { if (r.isSuccess()) { window.showFor(name.equals("alice_preview") ? "bob_preview" : "alice_preview"); ready.countDown(); } }
                    public void onFileTransferUpdated(FileTransferUpdate u) { window.update(u); }
                    public void onFileRequest(FileMessage m) { window.showFor(null); }
                    public void onError(ResultMessage r) { JOptionPane.showMessageDialog(window, r.getMessage()); }
                    public void onRegisterResult(ResultMessage r) { }
                    public void onPrivateMessage(PrivateMessage m) { }
                    public void onGroupMessage(GroupMessage m) { }
                    public void onOnlineUsersChanged(List<UserSummary> u) { }
                    public void onFileProgress(String id, long n, long total) { }
                    public void onDisconnected(Throwable cause) { }
                });
                client.connect("127.0.0.1", server.tcpPort());
            });
            if (!ready.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Local preview failed to connect");
        }
    }
}

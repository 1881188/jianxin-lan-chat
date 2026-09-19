package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/** Shared local event plumbing. No persistence or server implementation dependency. */
abstract class AbstractChatGateway implements ChatGateway {
    private final CopyOnWriteArrayList<ClientEventListener> listeners = new CopyOnWriteArrayList<>();
    protected volatile ClientConnectionState state = ClientConnectionState.DISCONNECTED;
    protected volatile boolean closed;
    protected volatile String username;

    public final void addListener(ClientEventListener listener) { listeners.addIfAbsent(Objects.requireNonNull(listener)); }
    public final void removeListener(ClientEventListener listener) { listeners.remove(listener); }
    protected final void emit(Consumer<ClientEventListener> event) {
        for (var listener : listeners) SwingUtilities.invokeLater(() -> {
            if (!listeners.contains(listener)) return;
            try { event.accept(listener); }
            catch (RuntimeException failure) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,
                        "Client listener failed: " + failure.getClass().getSimpleName());
            }
        });
    }
    protected final void transition(ClientConnectionState next) {
        state = next;
        emit(l -> l.onConnectionStateChanged(next));
    }
    protected final void error(ErrorCode code, String text) {
        var result = new ResultMessage(MessageType.ERROR, false, code, text);
        emit(l -> l.onError(result));
    }
    protected static boolean blank(String text) { return text == null || text.isBlank(); }
    public void sendGroup(long id, String text) { error(ErrorCode.UNSUPPORTED_MESSAGE, "群聊将在后续阶段开放"); }
    public void requestFile(String receiver, Path file) { error(ErrorCode.UNSUPPORTED_MESSAGE, "文件传输将在后续阶段开放"); }
    public void acceptFile(String id, Path path) { error(ErrorCode.UNSUPPORTED_MESSAGE, "文件传输尚未开放"); }
    public void rejectFile(String id) { error(ErrorCode.UNSUPPORTED_MESSAGE, "文件传输尚未开放"); }
}

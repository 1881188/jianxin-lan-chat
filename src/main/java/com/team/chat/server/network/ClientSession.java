package com.team.chat.server.network;

import com.team.chat.common.exception.ProtocolException;
import com.team.chat.common.model.ChatMessage;
import com.team.chat.common.model.ResultMessage;
import com.team.chat.common.protocol.ErrorCode;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.common.protocol.ProtocolConstants;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Owns one TCP connection. A single receive worker should call readMessage(). */
public final class ClientSession implements AutoCloseable {
    private final Socket socket;
    private final ObjectOutputStream output;
    private final ObjectInputStream input;
    private final Object sendLock = new Object();
    private final Object readLock = new Object();
    private final Object lifecycleLock = new Object();
    private final List<Runnable> closeListeners = new ArrayList<>();
    private volatile boolean closed;
    private volatile String username;
    private volatile long lastActiveAt = System.currentTimeMillis();
    private long lastActivityNanos = System.nanoTime();

    /** Creates/flushed output first. The stream-header handshake has a five-second timeout. */
    public ClientSession(Socket socket) throws IOException {
        this(socket, 5_000);
    }

    public ClientSession(Socket socket, int handshakeTimeoutMillis) throws IOException {
        this.socket = Objects.requireNonNull(socket, "socket");
        socket.setTcpNoDelay(true);
        if (handshakeTimeoutMillis <= 0) {
            throw new IllegalArgumentException("handshakeTimeoutMillis must be positive");
        }
        try {
            int previousTimeout = socket.getSoTimeout();
            socket.setSoTimeout(handshakeTimeoutMillis);
            output = new ObjectOutputStream(socket.getOutputStream());
            output.flush();
            input = new ObjectInputStream(socket.getInputStream());
            input.setObjectInputFilter(SessionProtocol::filter);
            socket.setSoTimeout(previousTimeout);
            lastActivityNanos = System.nanoTime();
        } catch (IOException | RuntimeException failure) {
            try { socket.close(); } catch (IOException closeFailure) { failure.addSuppressed(closeFailure); }
            throw failure;
        }
    }

    /** Serializes the entire write/reset/flush sequence so concurrent sends cannot interleave. */
    public void send(ChatMessage message) throws IOException {
        Objects.requireNonNull(message, "message");
        try {
            synchronized (sendLock) {
                if (closed) throw new IOException("Session is closed");
                output.writeObject(message);
                output.reset();
                output.flush();
            }
        } catch (IOException failure) {
            close();
            throw failure;
        }
    }

    /** Validates wire data again: Serializable bypasses ordinary DTO constructors. */
    public ChatMessage readMessage() throws IOException, ProtocolException {
        try {
            synchronized (readLock) {
                if (closed) throw new IOException("Session is closed");
                Object value = input.readObject();
                ChatMessage message = SessionProtocol.validate(value);
                if (message.getProtocolVersion() != ProtocolConstants.PROTOCOL_VERSION) {
                    try {
                        send(new ResultMessage(MessageType.ERROR, false,
                                ErrorCode.PROTOCOL_VERSION_MISMATCH, "Unsupported protocol version"));
                    } catch (IOException ignored) {
                        // The original protocol error remains the reason for disconnecting.
                    }
                    throw new ProtocolException("Unsupported protocol version");
                }
                synchronized (lifecycleLock) {
                    if (closed) throw new IOException("Session is closed");
                    lastActiveAt = System.currentTimeMillis();
                    lastActivityNanos = System.nanoTime();
                }
                return message;
            }
        } catch (ClassNotFoundException failure) {
            close();
            throw new ProtocolException("Unknown serialized class", failure);
        } catch (IOException | ProtocolException failure) {
            close();
            throw failure;
        }
    }

    public Optional<String> username() { return Optional.ofNullable(username); }

    /** Called only after authentication succeeds, normally by SessionManager.bind(). */
    public void bindUsername(String username) {
        Objects.requireNonNull(username, "username");
        if (username.isBlank()) throw new IllegalArgumentException("username is blank");
        synchronized (lifecycleLock) {
            if (closed) throw new IllegalStateException("Cannot bind a closed session");
            if (this.username != null && !this.username.equals(username)) {
                throw new IllegalStateException("A connection cannot change its authenticated identity");
            }
            this.username = username;
        }
    }

    public long lastActiveAt() { return lastActiveAt; }
    public boolean isClosed() { return closed; }

    /** Each registration runs once, also when registered after close. Never runs under lifecycleLock. */
    public void onClose(Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        synchronized (lifecycleLock) {
            if (!closed) {
                closeListeners.add(listener);
                return;
            }
        }
        listener.run();
    }

    /** Closing the socket first unblocks pending reads/writes without acquiring either I/O lock. */
    @Override
    public void close() { closeConnection(0); }

    /** Monotonic deadline; serializes expiry with received activity, never waits for I/O locks. */
    public boolean closeIfInactive(long timeoutNanos) {
        if (timeoutNanos <= 0) throw new IllegalArgumentException("timeoutNanos must be positive");
        return closeConnection(timeoutNanos);
    }

    private boolean closeConnection(long timeoutNanos) {
        List<Runnable> listeners;
        synchronized (lifecycleLock) {
            if (closed || (timeoutNanos > 0 && System.nanoTime() - lastActivityNanos < timeoutNanos)) return false;
            closed = true;
            listeners = List.copyOf(closeListeners);
            closeListeners.clear();
        }
        try { socket.close(); } catch (IOException ignored) { /* Best-effort, idempotent teardown. */ }
        for (Runnable listener : listeners) {
            try { listener.run(); } catch (RuntimeException failure) {
                System.getLogger(ClientSession.class.getName()).log(System.Logger.Level.WARNING,
                        "Session close listener failed", failure);
            }
        }
        return true;
    }
}

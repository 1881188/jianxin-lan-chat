package com.team.chat.server.session;

import com.team.chat.common.exception.DuplicateLoginException;
import com.team.chat.common.model.OnlineUsersMessage;
import com.team.chat.common.model.ResultMessage;
import com.team.chat.common.model.UserSummary;
import com.team.chat.server.network.ClientSession;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory authenticated sessions. No database or password handling. */
public final class SessionManager {
    private record Entry(UserSummary user, ClientSession session) { }
    private final ConcurrentHashMap<String, Entry> sessions = new ConcurrentHashMap<>();
    private final java.util.HashSet<String> pendingLogins = new java.util.HashSet<>();
    private final Object membershipLock = new Object();
    private final Object broadcastLock = new Object();

    /** Compatibility entry point when no nickname is available yet. */
    public void bind(String username, ClientSession session) throws DuplicateLoginException {
        bind(new UserSummary(username, username, "ONLINE"), session);
    }

    /** Uses the UserSummary returned by member B's authentication service. */
    public void bind(UserSummary user, ClientSession session) throws DuplicateLoginException {
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(session, "session");
        if (user.username().isBlank()) throw new IllegalArgumentException("username is blank");
        synchronized (membershipLock) {
            if (session.isClosed()) throw new IllegalStateException("Cannot bind a closed session");
            if (pendingLogins.contains(user.username())) throw new DuplicateLoginException("Username login is pending");
            Entry existing = sessions.get(user.username());
            if (existing != null && existing.session().isClosed()) {
                sessions.remove(user.username(), existing);
                existing = null;
            }
            if (existing != null && existing.session() != session) {
                throw new DuplicateLoginException("Username is already online");
            }
            session.bindUsername(user.username());
            if (existing != null) return; // Same connection/username is an idempotent bind.
            sessions.put(user.username(), new Entry(new UserSummary(user.username(), user.nickname(), "ONLINE"), session));
            session.onClose(() -> unbind(session));
        }
    }

    /** Reserve identity, send success outside membership lock, then make the session visible. */
    public void bindAndSendLoginResult(UserSummary user, ClientSession session, ResultMessage result)
            throws DuplicateLoginException, IOException {
        Objects.requireNonNull(user);
        Objects.requireNonNull(session);
        Objects.requireNonNull(result);
        if (user.username().isBlank()) throw new IllegalArgumentException("username is blank");
        if (result.getType() != com.team.chat.common.protocol.MessageType.LOGIN_RESULT || !result.isSuccess()) {
            throw new IllegalArgumentException("Expected successful LOGIN_RESULT");
        }
        bindAndSendAuthentication(user,session,result,null);
    }
    public void bindAndSendResumeResult(UserSummary user,ClientSession session,ClientSession previous,com.team.chat.common.model.ResumeResultMessage result)
            throws DuplicateLoginException,IOException {
        if(!result.isSuccess()||!user.username().equals(result.getUsername()))throw new IllegalArgumentException("Expected successful recovery");
        bindAndSendAuthentication(user,session,result,previous);
    }
    private void bindAndSendAuthentication(UserSummary user,ClientSession session,com.team.chat.common.model.ChatMessage result,ClientSession previous)
            throws DuplicateLoginException,IOException {
        synchronized (membershipLock) {
            if (session.isClosed() || session.username().isPresent()) throw new IllegalStateException("Session not available for login");
            Entry existing = sessions.get(user.username());
            if (pendingLogins.contains(user.username()) || (existing != null && !existing.session().isClosed() && existing.session()!=previous)) {
                throw new DuplicateLoginException("Username is already online");
            }
            pendingLogins.add(user.username());
        }
        try {
            if(previous!=null&&previous!=session)previous.close();
            session.bindUsername(user.username());
            session.send(result);
            synchronized (membershipLock) {
                if (session.isClosed()) throw new IOException("Session closed during login");
                sessions.put(user.username(), new Entry(new UserSummary(user.username(), user.nickname(), "ONLINE"), session));
                session.onClose(() -> unbind(session));
            }
        } catch (IOException | RuntimeException failure) {
            session.close();
            throw failure;
        } finally {
            synchronized (membershipLock) { pendingLogins.remove(user.username()); }
        }
    }

    public Optional<ClientSession> find(String username) {
        Entry entry = sessions.get(Objects.requireNonNull(username, "username"));
        return entry == null || entry.session().isClosed() ? Optional.empty() : Optional.of(entry.session());
    }

    /** Conditional removal prevents an old connection from removing a newer login. Does not close the socket. */
    public void unbind(ClientSession session) {
        Objects.requireNonNull(session, "session");
        synchronized (membershipLock) {
            session.username().ifPresent(username -> {
                Entry entry = sessions.get(username);
                if (entry != null && entry.session() == session) sessions.remove(username, entry);
            });
        }
    }

    public List<UserSummary> onlineUsers() {
        return snapshot().stream().map(Entry::user).toList();
    }

    private List<Entry> snapshot() {
        synchronized (membershipLock) {
            return sessions.values().stream().filter(entry -> !entry.session().isClosed())
                    .sorted(Comparator.comparing(entry -> entry.user().username())).toList();
        }
    }

    /** Invoke from a server worker, never Swing EDT. No membership lock is held during I/O. */
    public void broadcastOnlineUsers() {
        synchronized (broadcastLock) {
            var recipients = new ArrayList<>(snapshot());
            // Each retry removes at least one failed recipient, so a failing broadcast is bounded.
            while (!recipients.isEmpty()) {
                recipients.removeIf(entry -> entry.session().isClosed()
                        || sessions.get(entry.user().username()) != entry);
                if (recipients.isEmpty()) return;
                var message = new OnlineUsersMessage(recipients.stream().map(Entry::user).toList());
                boolean failed = false;
                var iterator = recipients.iterator();
                while (iterator.hasNext()) {
                    Entry entry = iterator.next();
                    try {
                        entry.session().send(message);
                    } catch (IOException failure) {
                        entry.session().close();
                        unbind(entry.session());
                        iterator.remove();
                        failed = true;
                    }
                }
                if (!failed) return;
            }
        }
    }
}

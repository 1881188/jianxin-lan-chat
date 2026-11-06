package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import com.team.chat.service.UserService;
import java.io.IOException;
import java.util.Objects;

/** Adapts member B's real authentication service to the shared wire protocol. */
public final class LoginMessageHandler {
    private final UserService users;
    private final SessionManager sessions;
    private final Runnable broadcast;
    private final com.team.chat.server.session.ResumeSessions recoveries;

    public LoginMessageHandler(UserService users, SessionManager sessions, Runnable broadcast) {
        this(users,sessions,broadcast,null);
    }
    public LoginMessageHandler(UserService users,SessionManager sessions,Runnable broadcast,com.team.chat.server.session.ResumeSessions recoveries){
        this.recoveries=recoveries;
        this.users = Objects.requireNonNull(users);
        this.sessions = Objects.requireNonNull(sessions);
        this.broadcast = Objects.requireNonNull(broadcast);
    }

    public void register(ClientSession session, RegisterMessage message) throws ChatException {
        try {
            requireCredentials(message.getUsername(), message.getPassword());
            if (message.getNickname() == null || message.getNickname().isBlank()) {
                throw new IllegalArgumentException("Missing nickname");
            }
            users.register(message.getUsername(), message.getPassword(), message.getNickname());
            reply(session, MessageType.REGISTER_RESULT, ErrorCode.OK, "注册成功，请登录");
        } catch (DuplicateUsernameException failure) {
            reply(session, MessageType.REGISTER_RESULT, ErrorCode.DUPLICATE_USERNAME, "用户名已存在");
        } catch (DatabaseOperationException failure) {
            reply(session, MessageType.ERROR, ErrorCode.DATABASE_ERROR, "数据库操作失败，请稍后重试");
        } catch (IllegalArgumentException failure) {
            reply(session, MessageType.ERROR, ErrorCode.INVALID_REQUEST, "请填写完整的注册信息");
        }
    }

    public void login(ClientSession session, LoginMessage message) throws ChatException {
        try {
            requireCredentials(message.getUsername(), message.getPassword());
            UserSummary user = users.authenticate(message.getUsername(), message.getPassword());
            // Reserve the username before replying, but publish the session only after LOGIN_RESULT.
            sessions.bindAndSendLoginResult(user, session,
                    new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "登录成功"));
            if(recoveries!=null)session.send(recoveries.issue(user,session));
        } catch (AuthenticationException failure) {
            reply(session, MessageType.LOGIN_RESULT, ErrorCode.AUTHENTICATION_FAILED, "用户名或密码错误");
            return;
        } catch (DuplicateLoginException failure) {
            reply(session, MessageType.LOGIN_RESULT, ErrorCode.DUPLICATE_LOGIN, "该账号已在线");
            return;
        } catch (DatabaseOperationException failure) {
            reply(session, MessageType.ERROR, ErrorCode.DATABASE_ERROR, "数据库操作失败，请稍后重试");
            return;
        } catch (IllegalArgumentException failure) {
            reply(session, MessageType.ERROR, ErrorCode.INVALID_REQUEST, "请填写完整的登录信息");
            return;
        } catch (IOException failure) {
            session.close();
            throw new NetworkException("Login response failed", failure);
        }
        broadcast.run();
    }

    private static void requireCredentials(String username, String password) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw new IllegalArgumentException("Missing credentials");
        }
    }

    private static void reply(ClientSession session, MessageType type, ErrorCode code, String text)
            throws NetworkException {
        try { session.send(new ResultMessage(type, code == ErrorCode.OK, code, text)); }
        catch (IOException failure) { throw new NetworkException("Authentication response failed", failure); }
    }
}

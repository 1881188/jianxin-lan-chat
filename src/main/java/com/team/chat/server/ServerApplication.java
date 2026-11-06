package com.team.chat.server;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.repository.jdbc.JdbcUserRepository;
import com.team.chat.repository.jdbc.JdbcMessageRepository;
import com.team.chat.repository.jdbc.JdbcGroupRepository;
import com.team.chat.server.handler.*;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import com.team.chat.service.*;
import java.io.IOException;
import java.net.InetAddress;

/** Production assembly shared by ServerMain and real-client integration tests. */
public final class ServerApplication {
    private ServerApplication() { }

    public static ChatServer create(DatabaseManager database, InetAddress address, int tcpPort, int udpPort)
            throws DatabaseOperationException {
        new SchemaInitializer(database).initialize();
        var users = new UserService(new JdbcUserRepository(database), new PasswordHasher());
        var sessions = new SessionManager();
        var router = new MessageRouter();
        var server = new ChatServer(address, tcpPort, udpPort, 32, 5_000, router, sessions);
        var recoveries=new com.team.chat.server.session.ResumeSessions(sessions);
        var authentication = new LoginMessageHandler(users, sessions, server::requestOnlineUsersBroadcast,recoveries);
        router.register(MessageType.RESUME_REQUEST,ResumeRequestMessage.class,new ResumeMessageHandler(recoveries,server::requestOnlineUsersBroadcast));
        router.register(MessageType.REGISTER, RegisterMessage.class, authentication::register);
        router.register(MessageType.LOGIN, LoginMessage.class, authentication::login);
        router.register(MessageType.CONTACT_REQUEST, ContactRequestMessage.class,
                new ContactMessageHandler(sessions,new com.team.chat.repository.jdbc.JdbcContactDirectory(database)));
        var deliveries = new com.team.chat.repository.jdbc.JdbcDeliveryStore(database);
        var friends=new com.team.chat.repository.jdbc.JdbcFriendStore(database);
        new QueuedChatHandler(sessions,deliveries,friends::requireFriends).register(router);
        router.register(MessageType.FRIEND_REQUEST,FriendRequestMessage.class,new FriendMessageHandler(sessions,friends));
        new DeliveryRequestHandler(sessions, deliveries).register(router);
        router.register(MessageType.HISTORY_DAYS_REQUEST,HistoryDaysRequestMessage.class,
                new HistoryDaysMessageHandler(new com.team.chat.repository.jdbc.JdbcHistoryQuery(database),sessions));
        var groupService = new GroupService(new JdbcGroupRepository(database), new JdbcUserRepository(database));
        new GroupManagementHandler(sessions,
                new com.team.chat.server.group.ServiceGroupManagementOperations(groupService),
                new com.team.chat.repository.jdbc.JdbcGroupReadStore(database)).register(router);
        router.register(MessageType.HISTORY_REQUEST, HistoryRequestMessage.class,
                new HistoryMessageHandler(new HistoryService(new JdbcMessageRepository(database),
                        groupService),new com.team.chat.repository.jdbc.JdbcHistoryQuery(database)));
        router.register(MessageType.HEARTBEAT, SystemMessage.class, (session, message) -> {
            try { session.send(new SystemMessage(MessageType.HEARTBEAT, ProtocolConstants.SERVER_SENDER)); }
            catch (IOException failure) { throw new NetworkException("Heartbeat response failed", failure); }
        });
        router.register(MessageType.LOGOUT, SystemMessage.class, (session, message) -> {recoveries.revoke(session);session.close();});
        try{
            var attachments=new AttachmentMessageHandler(sessions,new com.team.chat.repository.jdbc.JdbcAttachmentStore(database),
                    database.databasePath().getParent().resolve("attachments").resolve(database.databasePath().getFileName().toString()));
            server.attachAttachments(attachments);router.register(MessageType.ATTACHMENT_REQUEST,AttachmentRequestMessage.class,attachments);
        }catch(DatabaseOperationException|RuntimeException failure){server.close();throw failure;}
        var files = new FileTransferService(new JdbcMessageRepository(database));
        try{files.failIncompleteTransfers();}catch(DatabaseOperationException failure){server.close();throw failure;}
        var coordinator = new com.team.chat.server.transfer.FileTransferCoordinator(sessions,
                new com.team.chat.server.transfer.FileTransferStore() {
                    public void create(FileMessage request) throws DatabaseOperationException { files.create(request); }
                    public boolean transition(String id, FileTransferStatus expected, FileTransferStatus next)
                            throws DatabaseOperationException { return files.transition(id, expected, next); }
                },friends::requireFriends);
        try {
            server.attachFileTransfers(coordinator);
            coordinator.register(router);
        } catch (RuntimeException failure) { coordinator.close(); server.close(); throw failure; }
        return server;
    }
}

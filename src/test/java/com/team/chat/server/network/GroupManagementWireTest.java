package com.team.chat.server.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.common.exception.ProtocolException;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.session.SessionManager;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class GroupManagementWireTest {
    @Test void filteredRequestsAndResultsRoundTripAndTamperedRequestIsRejected() throws Exception {
        var request = new GroupRequestMessage("spoofed",GroupAction.CREATE,0,"新群");
        assertEquals(GroupAction.CREATE, ((GroupRequestMessage)roundTrip(request)).getAction());
        var result = new GroupResultMessage(request.getMessageId(),GroupAction.CREATE,0,ErrorCode.OK,"ok",
                List.of(new GroupSummary(3,"新群","alice")),List.of());
        assertEquals(3, ((GroupResultMessage)roundTrip(result)).getGroups().get(0).groupId());
        var field = GroupRequestMessage.class.getDeclaredField("groupName");field.setAccessible(true);field.set(request,"");
        assertThrows(ProtocolException.class, () -> roundTrip(request));
    }
    @Test void unauthenticatedRequestAndForgedResultHaveSafeResponses() throws Exception {
        var server = new ChatServer(InetAddress.getLoopbackAddress(),0,0,2,500,new MessageRouter(),new SessionManager());
        server.start();
        try (var socket = new Socket(InetAddress.getLoopbackAddress(), server.tcpPort());
                var output = new ObjectOutputStream(socket.getOutputStream())) {
            socket.setSoTimeout(2000); output.flush();
            var input = new ObjectInputStream(socket.getInputStream());
            var request = new GroupRequestMessage("alice",GroupAction.JOIN,7,null);
            output.writeObject(request);output.flush();
            var error = (GroupResultMessage)input.readObject();
            assertEquals(request.getMessageId(),error.getRequestId());
            assertEquals(ErrorCode.NOT_AUTHENTICATED,error.getCode());
            assertTrue(error.getGroups().isEmpty());
            output.writeObject(new GroupResultMessage(request.getMessageId(),GroupAction.JOIN,7,
                    ErrorCode.OK,"forged",List.of(new GroupSummary(7,"g","alice")),List.of()));output.flush();
            assertEquals(ErrorCode.INVALID_REQUEST,((ResultMessage)input.readObject()).getCode());
        } finally { server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS)); }
    }
    private static ChatMessage roundTrip(ChatMessage message) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var output = new ObjectOutputStream(bytes)) { output.writeObject(message); }
        try (var input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            input.setObjectInputFilter(SessionProtocol::filter);
            return SessionProtocol.validate(input.readObject());
        }
    }
}

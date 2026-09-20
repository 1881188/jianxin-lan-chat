package com.team.chat.client.network;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.LoopbackConnection;
import com.team.chat.server.handler.*;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class HistoryProtocolTest {
    HistoryEntry entry(String id,long time){return new HistoryEntry(id,MessageType.GROUP_CHAT,"alice",null,7,"hello",time);}
    HistoryResultMessage page(List<HistoryEntry> entries,boolean more,HistoryCursor cursor){
        return new HistoryResultMessage(UUID.randomUUID().toString(),MessageType.GROUP_CHAT,null,7,ErrorCode.OK,"ok",entries,more,cursor);
    }
    @Test void resultRoundTripUsesClientWhitelistAndPreservesCursor() throws Exception {
        var e=entry(UUID.randomUUID().toString(),10); var list=new ArrayList<>(List.of(e));
        var result=page(list,true,e.cursor()); list.clear();
        var bytes=new ByteArrayOutputStream();
        try(var out=new ObjectOutputStream(bytes)){out.writeObject(result);}
        try(var in=new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))){
            in.setObjectInputFilter(IncomingMessages::filter);
            var restored=(HistoryResultMessage)IncomingMessages.validate(in.readObject());
            assertEquals(result.getRequestId(),restored.getRequestId()); assertEquals(List.of(e),restored.getEntries());
            assertEquals(e.cursor(),restored.getNextCursor());
            assertThrows(UnsupportedOperationException.class,()->restored.getEntries().clear());
        }
    }
    @Test void requestPassesServerWhitelistAndRouter() throws Exception {
        var request=new HistoryRequestMessage("untrusted",MessageType.PRIVATE_CHAT,"bob",0,30,new HistoryCursor(5,UUID.randomUUID().toString()));
        try(var connection=new LoopbackConnection()){
            connection.write(request); var received=(HistoryRequestMessage)connection.server.readMessage();
            assertEquals(request.getBefore(),received.getBefore());
            var router=new MessageRouter(); var seen=new ArrayList<String>();
            router.register(MessageType.HISTORY_REQUEST,HistoryRequestMessage.class,(session,h)->seen.add(h.getPeerUsername()));
            router.route(connection.server,received); assertEquals(List.of("bob"),seen);
        }
    }
    @Test void invalidTargetsLimitsAndFailurePagesAreRejected(){
        for(int limit:new int[]{0,101}) assertThrows(IllegalArgumentException.class,()->new HistoryRequestMessage("a",MessageType.GROUP_CHAT,null,7,limit,null));
        assertThrows(IllegalArgumentException.class,()->new HistoryRequestMessage("a",MessageType.GROUP_CHAT,"bob",7,30,null));
        assertThrows(IllegalArgumentException.class,()->new HistoryRequestMessage("a",MessageType.PRIVATE_CHAT,null,0,30,null));
        var e=entry(UUID.randomUUID().toString(),1);
        assertThrows(IllegalArgumentException.class,()->new HistoryResultMessage(UUID.randomUUID().toString(),MessageType.GROUP_CHAT,null,7,ErrorCode.DATABASE_ERROR,"failure",List.of(e),false,null));
        assertThrows(IllegalArgumentException.class,()->page(Collections.nCopies(101,e),false,null));
    }
    @Test void orderingAndPaginationBoundariesAreChecked(){
        var a=entry("00000000-0000-0000-0000-000000000001",1);
        var b=entry("00000000-0000-0000-0000-000000000002",1);
        assertDoesNotThrow(()->page(List.of(a,b),true,a.cursor()));
        assertThrows(IllegalArgumentException.class,()->page(List.of(b,a),false,null));
        assertThrows(IllegalArgumentException.class,()->page(List.of(a,a),false,null));
        assertThrows(IllegalArgumentException.class,()->page(List.of(a,b),true,b.cursor()));
        assertThrows(IllegalArgumentException.class,()->page(List.of(),true,a.cursor()));
        assertDoesNotThrow(()->page(List.of(),false,null));
    }
    @Test void serverReturnsCorrelatedAuthAndUnsupportedErrorsAndRejectsForgedResponse() throws Exception {
        var sessions=new SessionManager(); var router=new MessageRouter();
        var server=new ChatServer(InetAddress.getLoopbackAddress(),0,0,4,1000,router,sessions);
        router.register(MessageType.LOGIN,LoginMessage.class,(session,m)->sessions.bind(m.getUsername(),session));
        server.start();
        try(var socket=new Socket(InetAddress.getLoopbackAddress(),server.tcpPort())){
            socket.setSoTimeout(3000); var out=new ObjectOutputStream(socket.getOutputStream());out.flush();
            var in=new ObjectInputStream(socket.getInputStream());in.setObjectInputFilter(IncomingMessages::filter);
            var request=new HistoryRequestMessage("forged",MessageType.GROUP_CHAT,null,7,30,null);
            out.writeObject(request);out.flush();
            var denied=(HistoryResultMessage)in.readObject();
            assertEquals(request.getMessageId(),denied.getRequestId());assertEquals(ErrorCode.NOT_AUTHENTICATED,denied.getCode());
            out.writeObject(new LoginMessage("alice","fixture"));out.writeObject(request);out.flush();
            var unsupported=(HistoryResultMessage)in.readObject();assertEquals(ErrorCode.UNSUPPORTED_MESSAGE,unsupported.getCode());
            assertEquals(request.getMessageId(),unsupported.getRequestId());
            out.writeObject(page(List.of(),false,null));out.flush();
            assertEquals(ErrorCode.INVALID_REQUEST,((ResultMessage)in.readObject()).getCode());
        } finally {server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS));}
    }
}

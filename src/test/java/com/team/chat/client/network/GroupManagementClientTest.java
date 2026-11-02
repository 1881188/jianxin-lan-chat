package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class GroupManagementClientTest {
    GroupRequestMessage request(GroupAction action,long id,String name) {
        return new GroupRequestMessage("alice",action,id,name);
    }
    @Test void correlationIsBoundedOneShotAndRejectsWrongAction() throws Exception {
        var pending=new GroupRequests();var request=request(GroupAction.LIST_MINE,0,null);
        assertTrue(pending.add(request));assertFalse(pending.add(request));
        var wrong=new GroupResultMessage(request.getMessageId(),GroupAction.CREATE,0,ErrorCode.OK,"ok",
                List.of(new GroupSummary(7,"test","alice")),List.of());
        assertThrows(IOException.class,()->pending.accept(wrong,"alice"));
        assertTrue(pending.contains(request.getMessageId()));
        var result=GroupRequests.failure(request,ErrorCode.UNSUPPORTED_MESSAGE,"not wired");
        assertTrue(pending.accept(result,"alice"));assertFalse(pending.accept(result,"alice"));
        for(int i=0;i<8;i++)assertTrue(pending.add(request(GroupAction.LIST_MINE,0,null)));
        assertFalse(pending.add(request(GroupAction.LIST_MINE,0,null)));
        assertEquals(8,pending.drain().size());assertTrue(pending.drain().isEmpty());
    }
    @Test void membershipAndCreatedOwnerMustMatchAuthenticatedUser() {
        var pending=new GroupRequests();var req=request(GroupAction.MEMBERS,1,null);pending.add(req);
        var result=new GroupResultMessage(req.getMessageId(),GroupAction.MEMBERS,1,ErrorCode.OK,"ok",
                List.of(new GroupSummary(1,"test","bob")),List.of("bob"));
        assertThrows(IOException.class,()->pending.accept(result,"alice"));
        pending.remove(req.getMessageId());assertFalse(pending.contains(req.getMessageId()));
        var create=request(GroupAction.CREATE,0,"new");pending.add(create);
        var wrong=new GroupResultMessage(create.getMessageId(),GroupAction.CREATE,0,ErrorCode.OK,"ok",
                List.of(new GroupSummary(9,"new","bob")),List.of());
        assertThrows(IOException.class,()->pending.accept(wrong,"alice"));
    }
    GroupResultMessage query(ChatGateway gateway,ClientProbe probe,GroupAction action,long id,String name) throws Exception {
        var req=request(action,id,name);gateway.requestGroup(req);
        var result=(GroupResultMessage)probe.await("management").value();
        assertEquals(req.getMessageId(),result.getRequestId());result.validateFields();return result;
    }
    @Test void demoSupportsSixActionsAndOwnerRulesThroughEdtCallbacks() throws Exception {
        try(var gateway=new MockChatGateway()) {
            var probe=new ClientProbe();gateway.addListener(probe);gateway.connect("demo",5050);
            probe.awaitState(ClientConnectionState.CONNECTED);gateway.login("alice","demo");probe.await("login");probe.await("users");
            assertEquals(2,query(gateway,probe,GroupAction.LIST_MINE,0,null).getGroups().size());
            var created=query(gateway,probe,GroupAction.CREATE,0,"新群");
            assertEquals(0,created.getGroupId());long id=created.getGroups().get(0).groupId();assertTrue(id>0);
            assertFalse(query(gateway,probe,GroupAction.LEAVE,id,null).isSuccess());
            assertTrue(query(gateway,probe,GroupAction.MEMBERS,id,null).getMembers().contains("alice"));
            assertTrue(query(gateway,probe,GroupAction.JOIN,3,null).isSuccess());
            assertFalse(query(gateway,probe,GroupAction.DISBAND,3,null).isSuccess());
            assertTrue(query(gateway,probe,GroupAction.LEAVE,3,null).isSuccess());
            assertFalse(query(gateway,probe,GroupAction.MEMBERS,3,null).isSuccess());
            assertTrue(query(gateway,probe,GroupAction.DISBAND,id,null).isSuccess());
            assertEquals(2,query(gateway,probe,GroupAction.LIST_MINE,0,null).getGroups().size());
        }
    }
    @Test void cancelledDemoMutationDoesNotCreateGroup() throws Exception {
        try(var gateway=new MockChatGateway()) {
            var probe=new ClientProbe();gateway.addListener(probe);gateway.connect("demo",5050);
            probe.awaitState(ClientConnectionState.CONNECTED);gateway.login("alice","demo");probe.await("login");probe.await("users");
            var req=request(GroupAction.CREATE,0,"cancelled");
            javax.swing.SwingUtilities.invokeAndWait(()->{gateway.requestGroup(req);gateway.cancelGroup(req.getMessageId());});
            assertEquals(2,query(gateway,probe,GroupAction.LIST_MINE,0,null).getGroups().size());
        }
    }
    @Test void realSocketRoutesAllSixResultsAndDrainsPendingOnDisconnect() throws Exception {
        // Transport fixture only; production business wiring remains A's responsibility.
        var router=new com.team.chat.server.handler.MessageRouter();
        var sessions=new com.team.chat.server.session.SessionManager();
        var demo=new DemoGroups();demo.reset("alice");
        router.register(MessageType.LOGIN,LoginMessage.class,(session,message)->{
            sessions.bind(message.getUsername(),session);
            try {session.send(new ResultMessage(MessageType.LOGIN_RESULT,true,ErrorCode.OK,"fixture"));}
            catch(IOException e){throw new com.team.chat.common.exception.NetworkException("send",e);}
        });
        router.register(MessageType.GROUP_REQUEST,GroupRequestMessage.class,(session,message)->{
            if(message.getGroupId()==999)return; // Deliberately pending when server closes.
            try {var result=demo.apply(message,"alice");session.send(result);session.send(result);}
            catch(IOException e){throw new com.team.chat.common.exception.NetworkException("send",e);}
        });
        var server=new com.team.chat.server.network.ChatServer(java.net.InetAddress.getLoopbackAddress(),0,0,4,1000,router,sessions);
        server.start();
        try(var client=new ChatClient()) {
            var probe=new ClientProbe();client.addListener(probe);client.connect("127.0.0.1",server.tcpPort());
            probe.awaitState(ClientConnectionState.CONNECTED);client.login("alice","fixture");probe.await("login");
            assertEquals(2,query(client,probe,GroupAction.LIST_MINE,0,null).getGroups().size());
            long id=query(client,probe,GroupAction.CREATE,0,"wire").getGroups().get(0).groupId();
            assertTrue(query(client,probe,GroupAction.JOIN,3,null).isSuccess());
            assertTrue(query(client,probe,GroupAction.MEMBERS,id,null).getMembers().contains("alice"));
            assertTrue(query(client,probe,GroupAction.LEAVE,3,null).isSuccess());
            assertTrue(query(client,probe,GroupAction.DISBAND,id,null).isSuccess());
            var pending=request(GroupAction.MEMBERS,999,null);client.requestGroup(pending);server.close();
            var failed=(GroupResultMessage)probe.await("management").value();
            assertEquals(pending.getMessageId(),failed.getRequestId());assertFalse(failed.isSuccess());
            probe.await("disconnected");
        }finally {server.close();assertTrue(server.awaitTermination(3,java.util.concurrent.TimeUnit.SECONDS));}
    }
}

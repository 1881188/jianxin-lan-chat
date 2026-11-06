package com.team.chat.client.network;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.IOException;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class FriendRequestsTest {
    FriendInvitation invitation(String sender,String receiver,String state){return new FriendInvitation(UUID.randomUUID().toString(),new UserSummary(sender,sender,"OFFLINE"),new UserSummary(receiver,receiver,"OFFLINE"),state,1);}
    @Test void responsesMustMatchRequestedActionAndBelongToAuthenticatedActor()throws Exception {
        var pending=new FriendRequests();var request=new FriendRequestMessage("alice",FriendAction.SEND,"bob",null);pending.add(request);
        assertThrows(IOException.class,()->pending.accept(new FriendResultMessage(request,ErrorCode.OK,"ok",List.of(invitation("carol","bob","PENDING"))),"alice"));
        var list=new FriendRequestMessage("alice",FriendAction.LIST,null,null);pending.add(list);
        assertThrows(IOException.class,()->pending.accept(new FriendResultMessage(list,ErrorCode.OK,"ok",List.of(invitation("alice","bob","ACCEPTED"))),"alice"));
        var decision=new FriendRequestMessage("bob",FriendAction.ACCEPT,null,UUID.randomUUID().toString());pending.add(decision);
        assertThrows(IOException.class,()->pending.accept(new FriendResultMessage(decision,ErrorCode.OK,"ok",List.of(invitation("alice","bob","ACCEPTED"))),"bob"));
    }
    @Test void cancelledLateAndDuplicateRepliesAreIgnoredAndPendingRequestsAreBounded()throws Exception {
        var pending=new FriendRequests();var request=new FriendRequestMessage("alice",FriendAction.LIST,null,null);assertTrue(pending.add(request));
        var result=new FriendResultMessage(request,ErrorCode.OK,"ok",List.of());assertTrue(pending.accept(result,"alice"));assertFalse(pending.accept(result,"alice"));
        for(int i=0;i<8;i++)assertTrue(pending.add(new FriendRequestMessage("alice",FriendAction.LIST,null,null)));
        assertFalse(pending.add(request));pending.clear();assertFalse(pending.accept(result,"alice"));
    }
    @Test void malformedDecisionsAndUnexpectedTargetFieldsAreRejected(){
        assertThrows(IllegalArgumentException.class,()->new FriendRequestMessage("a",FriendAction.ACCEPT,null,null));
        assertThrows(IllegalArgumentException.class,()->new FriendRequestMessage("a",FriendAction.LIST,"b",null));
        assertThrows(IllegalArgumentException.class,()->new FriendRequestMessage("a",FriendAction.SEND,"",null));
        assertThrows(IllegalArgumentException.class,()->new FriendRequestMessage("a",FriendAction.REJECT,"b",UUID.randomUUID().toString()));
    }
}

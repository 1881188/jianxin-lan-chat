package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContactRequestsTest {
    ContactResultMessage result(ContactRequestMessage request,String peer,String sender,String receiver){
        return new ContactResultMessage(request.getMessageId(),peer,ErrorCode.OK,"ok",List.of(new UserSummary("bob","小红","OFFLINE")),
                List.of(new HistoryEntry(UUID.randomUUID().toString(),MessageType.PRIVATE_CHAT,sender,receiver,0,"message",1)));
    }
    @Test void wrongTargetsAndForeignConversationsCannotPopulateTheCurrentAccount()throws Exception{
        var pending=new ContactRequests();var request=new ContactRequestMessage("alice",null);pending.add(request);
        assertThrows(IOException.class,()->pending.accept(result(request,"bob","bob","alice"),"alice"));
        pending.add(request);assertThrows(IOException.class,()->pending.accept(result(request,null,"bob","carol"),"alice"));
        pending.add(request);assertTrue(pending.accept(result(request,null,"bob","alice"),"alice"));
        assertFalse(pending.accept(result(request,null,"bob","alice"),"alice"));
    }
    @Test void cancellationAndCapacityBoundPendingRequests(){
        var pending=new ContactRequests();var request=new ContactRequestMessage("alice","bob");assertTrue(pending.add(request));assertFalse(pending.add(request));
        for(int i=0;i<7;i++)assertTrue(pending.add(new ContactRequestMessage("alice","u"+i)));
        assertFalse(pending.add(new ContactRequestMessage("alice",null)));pending.clear();assertTrue(pending.add(request));
        assertSame(request,pending.remove(request.getMessageId()));
    }
    @Test void actualClientFilterAllowsPublicProfilesButRejectsClientRequests()throws Exception{
        var request=new ContactRequestMessage("alice","bob");var response=result(request,"bob","bob","alice");
        var bytes=new ByteArrayOutputStream();try(var out=new ObjectOutputStream(bytes)){out.writeObject(response);}
        try(var in=new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))){in.setObjectInputFilter(IncomingMessages::filter);
            var copy=(ContactResultMessage)IncomingMessages.validate(in.readObject());assertEquals("小红",copy.getContacts().get(0).nickname());}
        assertThrows(IOException.class,()->IncomingMessages.validate(request));
    }
    @Test void contactPageProgressUsesDatabaseOrderForSupplementaryAccountCharacters()throws Exception{
        var request=new ContactRequestMessage("alice",null,"\uE000",false,0);var pending=new ContactRequests();pending.add(request);
        var users=new ArrayList<UserSummary>();
        for(int i=0;i<ContactRequestMessage.MAX_CONTACTS;i++)users.add(new UserSummary("\uD83D\uDE00"+i,"昵称","OFFLINE"));
        var result=new ContactResultMessage(request.getMessageId(),null,ErrorCode.OK,"ok",users,List.of(),new long[users.size()],new long[users.size()],users.get(users.size()-1).username());
        assertTrue(pending.accept(result,"alice"));
    }
}

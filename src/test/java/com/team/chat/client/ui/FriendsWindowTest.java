package com.team.chat.client.ui;
import com.team.chat.common.model.UserSummary;
import com.team.chat.common.protocol.FriendState;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class FriendsWindowTest {
    private static UserSummary user(String account,String name,String status,String remark,FriendState state){
        return new UserSummary(account,name,status,remark,state);
    }
    @Test void addressBookExcludesIncomingOutgoingAndDiscoveredUsersUntilAccepted(){
        var friend=user("bob","小红","OFFLINE",null,FriendState.FRIEND);
        var input=List.of(friend,user("carol","小绿","ONLINE",null,FriendState.INCOMING),
                user("dave","小明","ONLINE",null,FriendState.OUTGOING),user("eve","小白","ONLINE",null,FriendState.NONE));
        assertEquals(List.of(friend),FriendsWindow.matching(input,"",false));
        assertTrue(FriendsWindow.matching(input,"小绿",false).isEmpty());
    }
    @Test void remarkSearchStillFindsOriginalNicknameAndCaseInsensitiveAccount(){
        var friend=user("Bob_Test","小红","OFFLINE","项目搭档",FriendState.FRIEND);
        var input=List.of(friend);
        for(String query:List.of("小红","BOB_TEST","搭档","  项目  "))
            assertEquals(input,FriendsWindow.matching(input,query,false));
        assertTrue(FriendsWindow.matching(input,"不存在",false).isEmpty());
    }
    @Test void duplicateSourcesKeepOneAccountAndDoNotMergeSameNicknameUsers(){
        var first=user("bob","同名","ONLINE",null,FriendState.FRIEND);
        var second=user("carol","同名","BUSY",null,FriendState.FRIEND);
        assertEquals(List.of(first,second),FriendsWindow.matching(List.of(first,second,first),"同名",false));
    }
    @Test void busyUsersRemainOnlineAndDemoCanListLocalSampleContacts(){
        var busy=user("carol","小绿","BUSY",null,FriendState.NONE);
        assertTrue(FriendsWindow.online(busy));
        assertFalse(FriendsWindow.online(user("bob","小红","OFFLINE",null,FriendState.FRIEND)));
        assertEquals(List.of(busy),FriendsWindow.matching(List.of(busy),"",true));
        assertTrue(FriendsWindow.matching(List.of(busy),"",false).isEmpty());
    }
    @Test void chatActionUsesAccountInsteadOfNicknameOrPersonalRemark()throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(()->{
            var owner=new javax.swing.JFrame();owner.setSize(1200,800);
            try(var gateway=new com.team.chat.client.network.MockChatGateway();
                var directory=new PeopleDirectory(gateway,"alice",true)){
                var controller=new FriendController(gateway,"alice",directory,true,count->{},()->{});
                var friend=user("bob_test","小红","ONLINE","项目搭档",FriendState.FRIEND);
                var target=new java.util.concurrent.atomic.AtomicReference<String>();
                var window=new FriendsWindow(owner,directory,controller,()->List.of(friend),target::set,false);
                try{
                    javax.swing.JButton chat=findButton(window.getContentPane(),"去聊天");
                    assertNotNull(chat);chat.doClick();assertEquals("bob_test",target.get());
                }finally{window.dispose();controller.close();}
            }finally{owner.dispose();}
        });
    }
    @Test void interruptedSessionCanReopenAddressBookAndRefreshRequestsAfterResume()throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        javax.swing.SwingUtilities.invokeAndWait(()->{
            var requests=new java.util.ArrayList<com.team.chat.common.model.FriendRequestMessage>();
            var gateway=(com.team.chat.client.network.ChatGateway)java.lang.reflect.Proxy.newProxyInstance(
                    getClass().getClassLoader(),new Class<?>[]{com.team.chat.client.network.ChatGateway.class},
                    (proxy,method,args)->{
                        if(method.getName().equals("requestFriend"))requests.add((com.team.chat.common.model.FriendRequestMessage)args[0]);
                        return null;
                    });
            var owner=new javax.swing.JFrame();owner.setSize(1200,800);
            try(var directory=new PeopleDirectory(gateway,"alice",false)){
                var controller=new FriendController(gateway,"alice",directory,false,count->{},()->{});
                var friend=user("bob","小红","OFFLINE",null,FriendState.FRIEND);
                var window=new FriendsWindow(owner,directory,controller,()->List.of(friend),peer->{},false);
                try{
                    window.open(false);assertTrue(window.isVisible());
                    controller.onDisconnected(new java.io.IOException("test network interruption"));
                    assertFalse(window.isVisible());int count=requests.size();
                    controller.refresh();controller.send("bob");assertEquals(count,requests.size(),"Offline actions must not submit requests");
                    controller.onSessionResumed();assertEquals(count+1,requests.size());
                    var list=requests.get(requests.size()-1);
                    controller.onFriendResult(new com.team.chat.common.model.FriendResultMessage(list,
                            com.team.chat.common.protocol.ErrorCode.OK,"已刷新",List.of()));
                    window.open(true);assertTrue(window.isVisible(),"The retained address book must reopen after recovery");
                    assertEquals(count+2,requests.size(),"Reopened invitation tab can request fresh data");
                }finally{window.dispose();controller.close();}
            }finally{owner.dispose();}
        });
    }
    private static javax.swing.JButton findButton(java.awt.Container parent,String text){
        for(java.awt.Component child:parent.getComponents()){
            if(child instanceof javax.swing.JButton button&&text.equals(button.getText()))return button;
            if(child instanceof java.awt.Container nested){var found=findButton(nested,text);if(found!=null)return found;}
        }
        return null;
    }
}

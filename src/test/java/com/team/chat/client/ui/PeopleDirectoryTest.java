package com.team.chat.client.ui;
import com.team.chat.client.network.MockChatGateway;
import com.team.chat.common.model.UserSummary;
import com.team.chat.common.protocol.FriendState;
import java.util.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PeopleDirectoryTest {
    @Test void onlineBroadcastCannotReplacePersonalRemarkOrFriendshipAndClearRestoresNickname()throws Exception {
        SwingUtilities.invokeAndWait(()->{try(var gateway=new MockChatGateway();var people=new PeopleDirectory(gateway,"alice",true)){
            people.accept(List.of(new UserSummary("bob","小红","OFFLINE","室友",FriendState.FRIEND)),true);
            people.onOnlineUsersChanged(List.of(new UserSummary("bob","新昵称","ONLINE")));
            assertEquals("室友",people.name("bob"));assertEquals(FriendState.FRIEND,people.person("bob").friendship());
            people.accept(List.of(new UserSummary("bob","新昵称","ONLINE",null,FriendState.FRIEND)),true);assertEquals("新昵称",people.name("bob"));
            assertEquals("unknown",people.name("unknown"));
        }});
    }
    @Test void missingNicknameUsesUniqueAccountAndRemarkAlwaysHasPriority(){
        assertEquals("bob",new UserSummary("bob","","OFFLINE").displayName());
        assertEquals("室友",new UserSummary("bob","小红","OFFLINE","室友").displayName());
    }
}

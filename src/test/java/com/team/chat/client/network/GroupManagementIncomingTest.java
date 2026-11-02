package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GroupManagementIncomingTest {
    @Test void filteredGroupResultCarriesDetailsAndUntrustedRequestsAreRejected() throws Exception {
        var message = new GroupResultMessage(UUID.randomUUID().toString(), GroupAction.MEMBERS,7,
                ErrorCode.OK,"ok",List.of(new GroupSummary(7,"群","alice")),List.of("alice","bob"));
        var bytes = new ByteArrayOutputStream();
        try (var output = new ObjectOutputStream(bytes)) { output.writeObject(message); }
        try (var input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            input.setObjectInputFilter(IncomingMessages::filter);
            var result = (GroupResultMessage)IncomingMessages.validate(input.readObject());
            assertEquals(List.of("alice","bob"), result.getMembers());
        }
        assertThrows(IOException.class, () -> IncomingMessages.validate(new GroupRequestMessage("a",GroupAction.LIST_MINE,0,null)));
    }
}

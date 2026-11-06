package com.team.chat.common;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.junit.jupiter.api.Assertions.*;

class GroupManagementProtocolTest {
    private static final GroupSummary GROUP = new GroupSummary(7, "课程群", "alice");
    @ParameterizedTest @EnumSource(GroupAction.class)
    void successShapeMatchesActionAndPreservesCorrelation(GroupAction action) {
        long id = action == GroupAction.CREATE || action == GroupAction.LIST_MINE ? 0 : 7;
        var request = new GroupRequestMessage("spoofed", action, id, action == GroupAction.CREATE ? "课程群" : null,action==GroupAction.MARK_READ?1:0);
        var groups = action == GroupAction.LEAVE || action == GroupAction.DISBAND ? List.<GroupSummary>of() : List.of(GROUP);
        var members = action == GroupAction.MEMBERS ? List.of("alice", "bob") : List.<String>of();
        var result = new GroupResultMessage(request.getMessageId(), action, id, ErrorCode.OK, "ok", groups, members);
        assertEquals(request.getMessageId(), result.getRequestId());
        assertTrue(result.isSuccess());
        assertEquals(id, result.getGroupId());
    }
    @Test void groupReadRequiresPositiveBoundedTargetAndDoesNotAcceptReadFieldsOnOtherActions(){
        assertThrows(IllegalArgumentException.class,()->new GroupRequestMessage("a",GroupAction.MARK_READ,7,null));
        assertThrows(IllegalArgumentException.class,()->new GroupRequestMessage("a",GroupAction.MARK_READ,0,null,1));
        assertThrows(IllegalArgumentException.class,()->new GroupRequestMessage("a",GroupAction.LIST_MINE,0,null,1));
        assertThrows(IllegalArgumentException.class,()->new GroupSummary(7,"群","a",-1,0));
        assertThrows(IllegalArgumentException.class,()->result(GroupAction.MARK_READ,ErrorCode.OK,List.of(new GroupSummary(8,"别的群","a")),List.of()));
    }
    @Test void invalidTargetsNamesAndExtraneousFieldsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new GroupRequestMessage("a", null, 0, null));
        assertThrows(IllegalArgumentException.class, () -> new GroupRequestMessage("a", GroupAction.CREATE, 1, "g"));
        assertThrows(IllegalArgumentException.class, () -> new GroupRequestMessage("a", GroupAction.CREATE, 0, " "));
        assertThrows(IllegalArgumentException.class, () -> new GroupRequestMessage("a", GroupAction.CREATE, 0, "g".repeat(41)));
        assertThrows(IllegalArgumentException.class, () -> new GroupRequestMessage("a", GroupAction.LIST_MINE, 1, null));
        assertThrows(IllegalArgumentException.class, () -> new GroupRequestMessage("a", GroupAction.JOIN, 0, null));
        assertThrows(IllegalArgumentException.class, () -> new GroupRequestMessage("a", GroupAction.JOIN, 1, "g"));
    }
    @Test void errorsCannotLeakGroupOrMembershipData() {
        for (var code : List.of(ErrorCode.NOT_AUTHENTICATED, ErrorCode.GROUP_PERMISSION_DENIED)) {
            assertThrows(IllegalArgumentException.class, () -> result(GroupAction.MEMBERS, code, List.of(GROUP), List.of("alice")));
        }
    }
    @Test void mismatchesDuplicatesAndOversizedListsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> result(GroupAction.JOIN, ErrorCode.OK, List.of(new GroupSummary(8,"other","alice")),List.of()));
        assertThrows(IllegalArgumentException.class, () -> result(GroupAction.MEMBERS, ErrorCode.OK, List.of(GROUP),List.of("bob")));
        assertThrows(IllegalArgumentException.class, () -> result(GroupAction.MEMBERS, ErrorCode.OK, List.of(GROUP),List.of("alice","alice")));
        assertThrows(IllegalArgumentException.class, () -> result(GroupAction.LEAVE, ErrorCode.OK, List.of(GROUP),List.of()));
        assertThrows(IllegalArgumentException.class, () -> new GroupResultMessage(UUID.randomUUID().toString(), GroupAction.LIST_MINE,0,
                ErrorCode.OK,"ok", Collections.nCopies(101,GROUP),List.of()));
        assertThrows(IllegalArgumentException.class, () -> new GroupResultMessage(UUID.randomUUID().toString(), GroupAction.LIST_MINE,0,
                ErrorCode.OK,"ok", List.of(GROUP,GROUP),List.of()));
    }
    @Test void copiedPayloadCannotBeMutatedByCaller() {
        var groups = new ArrayList<>(List.of(GROUP));
        var members = new ArrayList<>(List.of("alice"));
        var response = result(GroupAction.MEMBERS, ErrorCode.OK, groups, members);
        groups.clear(); members.clear();
        assertEquals(List.of(GROUP), response.getGroups());
        assertEquals(List.of("alice"), response.getMembers());
        assertThrows(UnsupportedOperationException.class, () -> response.getMembers().clear());
        assertThrows(UnsupportedOperationException.class, () -> response.getGroups().clear());
    }
    private static GroupResultMessage result(GroupAction action, ErrorCode code, List<GroupSummary> groups,List<String> members) {
        return new GroupResultMessage(UUID.randomUUID().toString(),action,7,code,"ok",groups,members);
    }
}

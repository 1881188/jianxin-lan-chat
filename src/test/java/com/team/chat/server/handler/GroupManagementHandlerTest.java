package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.LoopbackConnection;
import com.team.chat.server.group.GroupManagementOperations;
import com.team.chat.server.session.SessionManager;
import java.lang.reflect.Proxy;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.junit.jupiter.api.Assertions.*;

/** Adapter fixtures only. Does not impersonate B's not-yet-integrated JDBC business implementation. */
@Timeout(10)
class GroupManagementHandlerTest {
    private static final ChatGroup GROUP = new ChatGroup(7L,"课程群","alice",1);
    private final SessionManager sessions = new SessionManager();
    private final List<String> actors = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    private GroupManagementOperations operations(String failingMethod, Exception failure) {
        return (GroupManagementOperations) Proxy.newProxyInstance(GroupManagementOperations.class.getClassLoader(),
                new Class<?>[]{GroupManagementOperations.class}, (proxy, method, args) -> {
                    calls.add(method.getName()); actors.add((String)args[0]);
                    if (method.getName().equals(failingMethod)) throw failure;
                    return switch (method.getName()) {
                        case "createGroup", "joinGroup" -> GROUP;
                        case "listMyGroups" -> List.of(GROUP);
                        case "listMembers" -> List.of("bob","alice");
                        default -> null;
                    };
                });
    }
    private static GroupRequestMessage request(GroupAction action) {
        return new GroupRequestMessage("forged-owner", action,
                action == GroupAction.CREATE || action == GroupAction.LIST_MINE ? 0 : 7,
                action == GroupAction.CREATE ? "课程群" : null,action==GroupAction.MARK_READ?1:0);
    }
    private GroupManagementHandler handler() { return new GroupManagementHandler(sessions,operations(null,null),new com.team.chat.repository.GroupReadStore(){
        public List<GroupSummary> enrich(String actor,List<GroupSummary> groups){actors.add(actor);return groups;}
        public void markRead(String actor,long id,long through){actors.add(actor);assertEquals(7,id);assertEquals(1,through);}
    }); }
    private GroupResultMessage invoke(LoopbackConnection c, GroupManagementHandler handler, GroupRequestMessage request) throws Exception {
        handler.handle(c.server,request);
        var result = (GroupResultMessage)c.read();
        assertEquals(request.getMessageId(),result.getRequestId());
        assertEquals(request.getAction(),result.getAction());
        assertEquals(request.getGroupId(),result.getGroupId());
        return result;
    }
    @ParameterizedTest @EnumSource(GroupAction.class)
    void routerPassesAuthenticatedIdentityNeverClaimedSender(GroupAction action) throws Exception {
        try (var c = new LoopbackConnection()) {
            sessions.bind("alice", c.server);
            var router = new MessageRouter(); handler().register(router);
            var request = request(action); router.route(c.server, request);
            var result = (GroupResultMessage)c.read();
            assertTrue(result.isSuccess()); assertEquals(request.getMessageId(),result.getRequestId());
            assertFalse(actors.isEmpty()); assertTrue(actors.stream().allMatch("alice"::equals));
            if (action == GroupAction.CREATE) assertEquals(7,result.getGroups().get(0).groupId());
            if (action == GroupAction.MEMBERS) assertEquals(List.of("alice","bob"),result.getMembers());
            if (action == GroupAction.LEAVE || action == GroupAction.DISBAND) assertTrue(result.getGroups().isEmpty());
        }
    }
    @Test void anonymousAndUnboundOldSessionNeverReachBusiness() throws Exception {
        try (var c = new LoopbackConnection()) {
            assertEquals(ErrorCode.NOT_AUTHENTICATED,invoke(c,handler(),request(GroupAction.CREATE)).getCode());
            sessions.bind("alice",c.server); sessions.unbind(c.server);
            assertEquals(ErrorCode.NOT_AUTHENTICATED,invoke(c,handler(),request(GroupAction.DISBAND)).getCode());
            assertTrue(calls.isEmpty());
        }
    }
    @Test void permissionDenialIsCorrelatedAndDoesNotLeakBusinessDetails() throws Exception {
        try (var c = new LoopbackConnection()) {
            sessions.bind("alice",c.server);
            var h = new GroupManagementHandler(sessions,operations("disbandGroup",new GroupPermissionException("secret-owner-and-members")));
            var result=invoke(c,h,request(GroupAction.DISBAND));
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,result.getCode());
            assertTrue(result.getGroups().isEmpty());assertTrue(result.getMembers().isEmpty());
            assertFalse(result.getMessage().contains("secret"));assertEquals(List.of("alice"),actors);
        }
    }
    @Test void databaseErrorsAreNotSuccessfulOrRepeatedAutomatically() throws Exception {
        try (var c = new LoopbackConnection()) {
            sessions.bind("alice",c.server);
            var h = new GroupManagementHandler(sessions,operations("createGroup",new DatabaseOperationException("secret-sql-path")));
            var result=invoke(c,h,request(GroupAction.CREATE));
            assertEquals(ErrorCode.DATABASE_ERROR,result.getCode());assertFalse(result.getMessage().contains("secret"));
            assertEquals(List.of("createGroup"),calls);
        }
    }
    @Test void unexpectedBusinessFailureIsSanitized() throws Exception {
        try (var c = new LoopbackConnection()) {
            sessions.bind("alice",c.server);
            var h = new GroupManagementHandler(sessions,operations("joinGroup",new IllegalStateException("secret")));
            assertEquals(ErrorCode.INTERNAL_ERROR,invoke(c,h,request(GroupAction.JOIN)).getCode());
            assertEquals(1,calls.size());
        }
    }
    @Test void malformedCreationNeverInvokesBusiness() throws Exception {
        try (var c = new LoopbackConnection()) {
            sessions.bind("alice",c.server);
            var request=request(GroupAction.CREATE);
            var field=GroupRequestMessage.class.getDeclaredField("groupName");field.setAccessible(true);field.set(request,"");
            assertEquals(ErrorCode.INVALID_REQUEST,invoke(c,handler(),request).getCode());assertTrue(calls.isEmpty());
        }
    }
    @Test void concurrentLeaveDoesNotDiscloseMembers() throws Exception {
        var ops = (GroupManagementOperations)Proxy.newProxyInstance(GroupManagementOperations.class.getClassLoader(),
                new Class<?>[]{GroupManagementOperations.class},(p,m,a)->m.getName().equals("listMyGroups")?List.of(GROUP):List.of("bob"));
        try (var c=new LoopbackConnection()) {
            sessions.bind("alice",c.server);
            var result=invoke(c,new GroupManagementHandler(sessions,ops),request(GroupAction.MEMBERS));
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,result.getCode());assertTrue(result.getMembers().isEmpty());
        }
    }
    @Test void malformedBusinessResultIsInternalErrorNotPartialSuccess() throws Exception {
        var ops = (GroupManagementOperations)Proxy.newProxyInstance(GroupManagementOperations.class.getClassLoader(),
                new Class<?>[]{GroupManagementOperations.class},(p,m,a)->List.of(GROUP,GROUP));
        try (var c=new LoopbackConnection()) {
            sessions.bind("alice",c.server);
            var result=invoke(c,new GroupManagementHandler(sessions,ops),request(GroupAction.LIST_MINE));
            assertEquals(ErrorCode.INTERNAL_ERROR,result.getCode());assertTrue(result.getGroups().isEmpty());
        }
    }
    @Test void duplicateRegistrationIsRejected() {
        var router=new MessageRouter();var h=handler();h.register(router);
        assertThrows(IllegalStateException.class,()->h.register(router));
    }
}

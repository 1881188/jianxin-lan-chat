package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.group.GroupManagementOperations;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.util.*;

/** Identity, dispatch, DTO conversion and sanitized correlated replies. No repository/SQL calls. */
public final class GroupManagementHandler implements MessageHandler<GroupRequestMessage> {
    private final SessionManager sessions;
    private final GroupManagementOperations groups;
    private final com.team.chat.repository.GroupReadStore readStore;
    private record Payload(String message, List<ChatGroup> groups, List<String> members) { }

    public GroupManagementHandler(SessionManager sessions, GroupManagementOperations groups) {
        this(sessions,groups,null);
    }
    public GroupManagementHandler(SessionManager sessions,GroupManagementOperations groups,com.team.chat.repository.GroupReadStore readStore){
        this.sessions = Objects.requireNonNull(sessions);
        this.groups = Objects.requireNonNull(groups);
        this.readStore=readStore;
    }
    /** Production calls this only after an adapter over B's real service is available. */
    public void register(MessageRouter router) {
        router.register(MessageType.GROUP_REQUEST, GroupRequestMessage.class, this);
    }
    @Override public void handle(ClientSession session, GroupRequestMessage request) throws ChatException {
        String actor = session.username().orElse(null);
        if (actor == null || sessions.find(actor).orElse(null) != session) {
            replyError(session, request, ErrorCode.NOT_AUTHENTICATED, "请先登录"); return;
        }
        try { request.validateFields(); }
        catch (IllegalArgumentException invalid) {
            replyError(session, request, ErrorCode.INVALID_REQUEST, "群管理参数无效"); return;
        }
        Payload payload;
        try { payload = execute(actor, request); }
        catch (GroupPermissionException denied) {
            replyError(session, request, ErrorCode.GROUP_PERMISSION_DENIED, "群操作无权限、群不存在或已达到群限制"); return;
        } catch (DatabaseOperationException unavailable) {
            replyError(session, request, ErrorCode.DATABASE_ERROR, "群操作数据库异常，结果未确认，请先刷新列表"); return;
        } catch (IllegalArgumentException invalid) {
            replyError(session, request, ErrorCode.INVALID_REQUEST, "群管理参数无效"); return;
        } catch (RuntimeException failure) {
            internalError(session, request, failure); return;
        }
        GroupResultMessage response;
        try {
            if (payload.groups().size() > GroupRequestMessage.MAX_GROUPS)
                throw new IllegalStateException("Too many groups in business result");
            var summaries = payload.groups().stream()
                    .sorted(Comparator.comparing(ChatGroup::id))
                    .map(group -> new GroupSummary(group.id(), group.name(), group.ownerUsername())).toList();
            if(readStore!=null&&!summaries.isEmpty()){
                summaries=readStore.enrich(actor,summaries);
                if(request.getAction()!=GroupAction.LIST_MINE&&summaries.size()!=payload.groups().size())
                    throw new GroupPermissionException("Membership changed while reading group state");
            }
            var members = new ArrayList<>(payload.members());
            members.sort(Comparator.naturalOrder());
            response = new GroupResultMessage(request.getMessageId(), request.getAction(), request.getGroupId(),
                    ErrorCode.OK, payload.message(), summaries, members);
        } catch(GroupPermissionException denied){
            replyError(session,request,ErrorCode.GROUP_PERMISSION_DENIED,"群不存在或你不是该群成员");return;
        } catch(DatabaseOperationException unavailable){
            replyError(session,request,ErrorCode.DATABASE_ERROR,"群未读状态暂未加载，请稍后刷新");return;
        } catch (RuntimeException invalidBusinessResult) {
            internalError(session, request, invalidBusinessResult); return;
        }
        send(session, response);
    }
    private Payload execute(String actor, GroupRequestMessage request)
            throws DatabaseOperationException, GroupPermissionException {
        long id = request.getGroupId();
        return switch (request.getAction()) {
            case CREATE -> new Payload("建群成功", List.of(groups.createGroup(actor, request.getGroupName())), List.of());
            case LIST_MINE -> new Payload("群列表已更新", List.copyOf(groups.listMyGroups(actor)), List.of());
            case JOIN -> new Payload("已加入群", List.of(groups.joinGroup(actor, id)), List.of());
            case MEMBERS -> {
                // Both B methods enforce the same authenticated actor. A concurrent leave fails closed.
                ChatGroup group = groups.listMyGroups(actor).stream().filter(g -> Objects.equals(g.id(), id))
                        .findFirst().orElseThrow(() -> new GroupPermissionException("Not a current member"));
                var members = List.copyOf(groups.listMembers(actor, id));
                if (!members.contains(actor)) throw new GroupPermissionException("Membership changed");
                yield new Payload("成员列表已更新", List.of(group), members);
            }
            case LEAVE -> { groups.leaveGroup(actor, id); yield new Payload("已退出群", List.of(), List.of()); }
            case DISBAND -> { groups.disbandGroup(actor, id); yield new Payload("群已解散", List.of(), List.of()); }
            case MARK_READ -> {
                if(readStore==null)throw new IllegalArgumentException("Group read state unavailable");
                readStore.markRead(actor,id,request.getReadThroughSequence());
                var group=groups.listMyGroups(actor).stream().filter(g->Objects.equals(g.id(),id)).findFirst()
                        .orElseThrow(()->new GroupPermissionException("No longer a member"));
                yield new Payload("群阅读位置已保存",List.of(group),List.of());
            }
        };
    }
    private void internalError(ClientSession session, GroupRequestMessage request, RuntimeException failure) throws NetworkException {
        System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,
                "Group operation failed: " + failure.getClass().getSimpleName());
        replyError(session, request, ErrorCode.INTERNAL_ERROR, "群操作结果未确认，请刷新列表，不要自动重复提交");
    }
    private static void replyError(ClientSession session, GroupRequestMessage request, ErrorCode code, String text) throws NetworkException {
        send(session, new GroupResultMessage(request.getMessageId(), request.getAction(), request.getGroupId(),
                code, text, List.of(), List.of()));
    }
    private static void send(ClientSession session, GroupResultMessage result) throws NetworkException {
        try { session.send(result); }
        catch (IOException failure) { session.close(); throw new NetworkException("Group response failed", failure); }
    }
}

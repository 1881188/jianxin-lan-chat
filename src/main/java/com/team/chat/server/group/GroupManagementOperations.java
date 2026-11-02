package com.team.chat.server.group;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.ChatGroup;
import java.util.List;

/** A-owned adapter boundary. Production delegates to B's service, never SQL in a handler.
 * Actor is the authenticated connection's username, never a client-supplied identity.
 * Implementations enforce membership/ownership, transactions and limits.
 */
public interface GroupManagementOperations {
    ChatGroup createGroup(String actor, String name) throws DatabaseOperationException, GroupPermissionException;
    List<ChatGroup> listMyGroups(String actor) throws DatabaseOperationException, GroupPermissionException;
    List<String> listMembers(String actor, long groupId) throws DatabaseOperationException, GroupPermissionException;
    ChatGroup joinGroup(String actor, long groupId) throws DatabaseOperationException, GroupPermissionException;
    void leaveGroup(String actor, long groupId) throws DatabaseOperationException, GroupPermissionException;
    void disbandGroup(String actor, long groupId) throws DatabaseOperationException, GroupPermissionException;
}

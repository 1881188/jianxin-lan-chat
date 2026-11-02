package com.team.chat.repository;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.ChatGroup;
import java.util.List;

/**
 * Group creation also creates the OWNER membership. Membership queries return usernames
 * in ascending order; missing groups return an empty list/false. Re-adding a member is idempotent.
 */
public interface GroupRepository extends Repository<ChatGroup, Long> {
    List<String> findMembers(long groupId) throws DatabaseOperationException;
    void addMember(long groupId, String username, String role) throws DatabaseOperationException;
    void removeMember(long groupId, String username) throws DatabaseOperationException;
    boolean isMember(long groupId, String username) throws DatabaseOperationException;

    /** Dynamic operations check permissions and limits in the same transaction as writes. */
    ChatGroup createGroup(String username, String name)
            throws DatabaseOperationException, GroupPermissionException;
    List<ChatGroup> listMyGroups(String username)
            throws DatabaseOperationException, GroupPermissionException;
    List<String> listMembers(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException;
    ChatGroup joinGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException;
    void leaveGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException;
    void disbandGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException;
}

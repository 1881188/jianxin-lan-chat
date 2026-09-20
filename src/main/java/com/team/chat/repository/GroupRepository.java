package com.team.chat.repository;

import com.team.chat.common.exception.DatabaseOperationException;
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
}

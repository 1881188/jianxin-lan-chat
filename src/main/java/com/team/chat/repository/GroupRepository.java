package com.team.chat.repository;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.ChatGroup;
import java.util.List;

/** Group membership queries return usernames in ascending order. */
public interface GroupRepository extends Repository<ChatGroup, Long> {
    List<String> findMembers(long groupId) throws DatabaseOperationException;
    void addMember(long groupId, String username, String role) throws DatabaseOperationException;
    void removeMember(long groupId, String username) throws DatabaseOperationException;
    boolean isMember(long groupId, String username) throws DatabaseOperationException;
}

package com.team.chat.service;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.ChatGroup;
import com.team.chat.repository.GroupRepository;
import com.team.chat.repository.UserRepository;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/** Group membership rules shared by server handlers and controlled initialization. */
public final class GroupService {
    private final GroupRepository groups;
    private final UserRepository users;

    public GroupService(GroupRepository groups, UserRepository users) {
        this.groups = Objects.requireNonNull(groups, "groups");
        this.users = Objects.requireNonNull(users, "users");
    }

    public boolean isMember(long groupId, String username) throws DatabaseOperationException {
        requireGroupId(groupId);
        requireText(username, "username");
        return groups.isMember(groupId, username);
    }

    public List<String> findMemberUsernames(long groupId) throws DatabaseOperationException {
        requireGroupId(groupId);
        return groups.findMembers(groupId);
    }

    /** Returns one stable member snapshot or rejects a missing group/non-member uniformly. */
    public List<String> requireMemberUsernames(long groupId, String username)
            throws GroupPermissionException, DatabaseOperationException {
        return listMembers(username, groupId);
    }

    /** username must come from A's authenticated session, never the request sender. */
    public ChatGroup createGroup(String username, String groupName)
            throws DatabaseOperationException, GroupPermissionException {
        requireActor(username);
        if (groupName == null || groupName.isBlank() || groupName.length() > 40) {
            throw new IllegalArgumentException("groupName must contain 1 to 40 Java characters");
        }
        return groups.createGroup(username, groupName);
    }

    public List<ChatGroup> listMyGroups(String username)
            throws DatabaseOperationException, GroupPermissionException {
        requireActor(username);
        return groups.listMyGroups(username);
    }

    public List<String> listMembers(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        requireGroupId(groupId);
        requireActor(username);
        return groups.listMembers(username, groupId);
    }

    public ChatGroup joinGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        requireGroupId(groupId);
        requireActor(username);
        return groups.joinGroup(username, groupId);
    }

    public void leaveGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        requireGroupId(groupId);
        requireActor(username);
        groups.leaveGroup(username, groupId);
    }

    public void disbandGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        requireGroupId(groupId);
        requireActor(username);
        groups.disbandGroup(username, groupId);
    }

    /**
     * Idempotently prepares the fixed group used for the first group-chat integration.
     * The repository atomically creates the group and owner membership.
     */
    public synchronized ChatGroup ensureFixedGroup(
            String name, String ownerUsername, Collection<String> memberUsernames)
            throws GroupPermissionException, DatabaseOperationException {
        // ponytail: one server/service instance; add a DB uniqueness key for multi-process startup.
        requireText(name, "name");
        requireText(ownerUsername, "ownerUsername");
        Objects.requireNonNull(memberUsernames, "memberUsernames");
        LinkedHashSet<String> members = new LinkedHashSet<>();
        members.add(ownerUsername);
        for (String username : memberUsernames) {
            requireText(username, "memberUsername");
            members.add(username);
        }
        for (String username : members) {
            if (!users.existsByUsername(username)) {
                throw new GroupPermissionException("Group user does not exist: " + username);
            }
        }
        ChatGroup group = groups.findAll().stream()
                .filter(item -> item.name().equals(name) && item.ownerUsername().equals(ownerUsername))
                .findFirst()
                .orElse(null);
        if (group == null) {
            group = groups.save(new ChatGroup(null, name, ownerUsername, System.currentTimeMillis()));
        }
        for (String username : members) {
            groups.addMember(group.id(), username,
                    username.equals(ownerUsername) ? "OWNER" : "MEMBER");
        }
        return group;
    }

    private static void requireGroupId(long groupId) {
        if (groupId <= 0) throw new IllegalArgumentException("groupId must be positive");
    }

    private void requireActor(String username)
            throws DatabaseOperationException, GroupPermissionException {
        if (username == null || username.isBlank() || username.length() > 100)
            throw new IllegalArgumentException("username must contain 1 to 100 Java characters");
        if (!users.existsByUsername(username))
            throw new GroupPermissionException("Authenticated user does not exist");
    }

    private static void requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}

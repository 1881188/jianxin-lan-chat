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
        requireGroupId(groupId);
        requireText(username, "username");
        if (groups.findById(groupId).isEmpty() || !groups.isMember(groupId, username)) {
            throw new GroupPermissionException("Group does not exist or user is not a member");
        }
        List<String> members = groups.findMembers(groupId);
        if (!members.contains(username)) {
            throw new GroupPermissionException("Group membership changed");
        }
        return List.copyOf(members);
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

    private static void requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}

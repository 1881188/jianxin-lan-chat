package com.team.chat.repository.memory;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.ChatGroup;
import com.team.chat.common.model.GroupMember;
import com.team.chat.common.model.GroupRequestMessage;
import com.team.chat.repository.GroupRepository;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Thread-safe in-memory group and membership repository. */
public final class MemoryGroupRepository implements GroupRepository {
    private final Map<Long, ChatGroup> groups = new HashMap<>();
    private final Map<Long, Map<String, String>> rolesByGroup = new HashMap<>();
    private long nextId = 1;

    @Override
    public synchronized ChatGroup save(ChatGroup entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        long id = entity.id() == null ? nextId++ : entity.id();
        if (groups.containsKey(id)) {
            throw new DatabaseOperationException("Group id already exists: " + id);
        }
        nextId = Math.max(nextId, id + 1);
        ChatGroup saved = entity.withId(id);
        groups.put(id, saved);
        Map<String, String> roles = new HashMap<>();
        roles.put(saved.ownerUsername(), "OWNER");
        rolesByGroup.put(id, roles);
        return saved;
    }

    @Override
    public synchronized Optional<ChatGroup> findById(Long id) {
        return Optional.ofNullable(groups.get(Objects.requireNonNull(id, "id")));
    }

    @Override
    public synchronized List<ChatGroup> findAll() {
        return groups.values().stream()
                .sorted(Comparator.comparingLong(ChatGroup::id))
                .toList();
    }

    @Override
    public synchronized ChatGroup update(ChatGroup entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        if (entity.id() == null || !groups.containsKey(entity.id())) {
            throw new DatabaseOperationException("Group does not exist: " + entity.id());
        }
        ChatGroup previous = groups.get(entity.id());
        if (!previous.ownerUsername().equals(entity.ownerUsername())
                || previous.createdAt() != entity.createdAt()) {
            throw new DatabaseOperationException("Group owner and creation time are immutable");
        }
        groups.put(entity.id(), entity);
        return entity;
    }

    @Override
    public synchronized boolean delete(Long id) {
        Objects.requireNonNull(id, "id");
        rolesByGroup.remove(id);
        return groups.remove(id) != null;
    }

    @Override
    public synchronized List<String> findMembers(long groupId) throws DatabaseOperationException {
        Map<String, String> roles = rolesByGroup.get(groupId);
        return roles == null ? List.of() : roles.keySet().stream().sorted().toList();
    }

    @Override
    public synchronized void addMember(long groupId, String username, String role)
            throws DatabaseOperationException {
        new GroupMember(groupId, username, role, System.currentTimeMillis());
        roles(groupId).putIfAbsent(username, role);
    }

    @Override
    public synchronized void removeMember(long groupId, String username)
            throws DatabaseOperationException {
        roles(groupId).remove(Objects.requireNonNull(username, "username"));
    }

    @Override
    public synchronized boolean isMember(long groupId, String username)
            throws DatabaseOperationException {
        Map<String, String> roles = rolesByGroup.get(groupId);
        return roles != null && roles.containsKey(Objects.requireNonNull(username, "username"));
    }

    @Override
    public synchronized ChatGroup createGroup(String username, String name)
            throws DatabaseOperationException, GroupPermissionException {
        requireGroupCapacity(username);
        return save(new ChatGroup(null, name, username, System.currentTimeMillis()));
    }

    @Override
    public synchronized List<ChatGroup> listMyGroups(String username) throws GroupPermissionException {
        List<ChatGroup> result = groups.values().stream()
                .filter(group -> rolesByGroup.get(group.id()).containsKey(username))
                .sorted(Comparator.comparingLong(ChatGroup::id)).toList();
        if (result.size() > GroupRequestMessage.MAX_GROUPS)
            throw new GroupPermissionException("Group list exceeds protocol limit");
        return result;
    }

    @Override
    public synchronized List<String> listMembers(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        requireMember(username, groupId);
        List<String> result = findMembers(groupId);
        if (result.size() > GroupRequestMessage.MAX_MEMBERS)
            throw new GroupPermissionException("Member list exceeds protocol limit");
        return result;
    }

    @Override
    public synchronized ChatGroup joinGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        ChatGroup group = requireGroup(groupId);
        if (rolesByGroup.get(groupId).containsKey(username)) return group;
        requireGroupCapacity(username);
        if (rolesByGroup.get(groupId).size() >= GroupRequestMessage.MAX_MEMBERS)
            throw new GroupPermissionException("Group member limit reached");
        addMember(groupId, username, "MEMBER");
        return group;
    }

    @Override
    public synchronized void leaveGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        ChatGroup group = requireMember(username, groupId);
        if (group.ownerUsername().equals(username))
            throw new GroupPermissionException("Owner must disband instead of leaving");
        removeMember(groupId, username);
    }

    @Override
    public synchronized void disbandGroup(String username, long groupId) throws GroupPermissionException {
        ChatGroup group = requireGroup(groupId);
        if (!group.ownerUsername().equals(username))
            throw new GroupPermissionException("Only the owner may disband a group");
        delete(groupId);
    }

    private void requireGroupCapacity(String username) throws GroupPermissionException {
        if (listMyGroups(username).size() >= GroupRequestMessage.MAX_GROUPS)
            throw new GroupPermissionException("User group limit reached");
    }

    private ChatGroup requireGroup(long groupId) throws GroupPermissionException {
        ChatGroup group = groups.get(groupId);
        if (group == null) throw new GroupPermissionException("Group does not exist or access denied");
        return group;
    }

    private ChatGroup requireMember(String username, long groupId) throws GroupPermissionException {
        ChatGroup group = requireGroup(groupId);
        if (!rolesByGroup.get(groupId).containsKey(username))
            throw new GroupPermissionException("Group does not exist or access denied");
        return group;
    }

    private Map<String, String> roles(long groupId) throws DatabaseOperationException {
        Map<String, String> roles = rolesByGroup.get(groupId);
        if (roles == null) throw new DatabaseOperationException("Group does not exist: " + groupId);
        return roles;
    }
}

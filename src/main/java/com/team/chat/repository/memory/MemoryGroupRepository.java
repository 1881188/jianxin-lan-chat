package com.team.chat.repository.memory;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.ChatGroup;
import com.team.chat.common.model.GroupMember;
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

    private Map<String, String> roles(long groupId) throws DatabaseOperationException {
        Map<String, String> roles = rolesByGroup.get(groupId);
        if (roles == null) throw new DatabaseOperationException("Group does not exist: " + groupId);
        return roles;
    }
}

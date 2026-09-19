package com.team.chat.repository.memory;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.User;
import com.team.chat.repository.UserRepository;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Thread-safe in-memory repository for development and service tests. */
public final class MemoryUserRepository implements UserRepository {
    private final Map<Long, User> usersById = new HashMap<>();
    private final Map<String, Long> idsByUsername = new HashMap<>();
    private long nextId = 1;

    @Override
    public synchronized User save(User entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        if (idsByUsername.containsKey(entity.username())) {
            throw new DatabaseOperationException("Username already exists: " + entity.username());
        }
        long id = entity.id() == null ? nextId++ : entity.id();
        if (usersById.containsKey(id)) {
            throw new DatabaseOperationException("User id already exists: " + id);
        }
        nextId = Math.max(nextId, id + 1);
        User saved = entity.withId(id);
        usersById.put(id, saved);
        idsByUsername.put(saved.username(), id);
        return saved;
    }

    @Override
    public synchronized Optional<User> findById(Long id) {
        return Optional.ofNullable(usersById.get(Objects.requireNonNull(id, "id")));
    }

    @Override
    public synchronized List<User> findAll() {
        return usersById.values().stream()
                .sorted(Comparator.comparingLong(User::id))
                .toList();
    }

    @Override
    public synchronized User update(User entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        if (entity.id() == null || !usersById.containsKey(entity.id())) {
            throw new DatabaseOperationException("User does not exist: " + entity.id());
        }
        User previous = usersById.get(entity.id());
        if (!previous.username().equals(entity.username())) {
            throw new DatabaseOperationException("Username is immutable");
        }
        usersById.put(entity.id(), entity);
        return entity;
    }

    @Override
    public synchronized boolean delete(Long id) {
        User removed = usersById.remove(Objects.requireNonNull(id, "id"));
        if (removed == null) return false;
        idsByUsername.remove(removed.username());
        return true;
    }

    @Override
    public synchronized Optional<User> findByUsername(String username) {
        Long id = idsByUsername.get(Objects.requireNonNull(username, "username"));
        return id == null ? Optional.empty() : Optional.of(usersById.get(id));
    }

    @Override
    public synchronized boolean existsByUsername(String username) {
        return idsByUsername.containsKey(Objects.requireNonNull(username, "username"));
    }
}

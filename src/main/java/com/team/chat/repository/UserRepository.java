package com.team.chat.repository;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.User;
import java.util.Optional;

/** Username lookup is exact and case-sensitive. */
public interface UserRepository extends Repository<User, Long> {
    Optional<User> findByUsername(String username) throws DatabaseOperationException;
    boolean existsByUsername(String username) throws DatabaseOperationException;
}

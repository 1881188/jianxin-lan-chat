package com.team.chat.service;

import com.team.chat.common.exception.AuthenticationException;
import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.exception.DuplicateUsernameException;
import com.team.chat.common.model.User;
import com.team.chat.common.model.UserSummary;
import com.team.chat.repository.UserRepository;
import java.util.Objects;

/** Registration and authentication rules used by the server login handler. */
public final class UserService {
    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;

    public UserService(UserRepository userRepository, PasswordHasher passwordHasher) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository");
        this.passwordHasher = Objects.requireNonNull(passwordHasher, "passwordHasher");
    }

    public UserSummary register(String username, String password, String nickname)
            throws DuplicateUsernameException, DatabaseOperationException {
        requireText(username, "username");
        requireText(nickname, "nickname");
        if (userRepository.existsByUsername(username)) {
            throw new DuplicateUsernameException(username);
        }
        PasswordHasher.HashResult credentials = passwordHasher.hash(password);
        try {
            User saved = userRepository.save(new User(
                    null, username, credentials.hash(), credentials.salt(), nickname,
                    System.currentTimeMillis()));
            return summary(saved, "OFFLINE");
        } catch (DatabaseOperationException exception) {
            if (userRepository.existsByUsername(username)) {
                throw new DuplicateUsernameException(username);
            }
            throw exception;
        }
    }

    public UserSummary authenticate(String username, String password)
            throws AuthenticationException, DatabaseOperationException {
        requireText(username, "username");
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new AuthenticationException("Invalid username or password"));
        if (!passwordHasher.verify(password, user.passwordHash(), user.passwordSalt())) {
            throw new AuthenticationException("Invalid username or password");
        }
        return summary(user, "ONLINE");
    }

    private static UserSummary summary(User user, String status) {
        return new UserSummary(user.username(), user.nickname(), status);
    }

    private static void requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}

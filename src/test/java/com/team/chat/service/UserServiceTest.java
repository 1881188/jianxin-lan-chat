package com.team.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.team.chat.common.exception.AuthenticationException;
import com.team.chat.common.exception.DuplicateUsernameException;
import com.team.chat.common.model.User;
import com.team.chat.repository.memory.MemoryUserRepository;
import org.junit.jupiter.api.Test;

class UserServiceTest {
    @Test
    void registersAndAuthenticatesWithoutStoringPlaintext() throws Exception {
        MemoryUserRepository repository = new MemoryUserRepository();
        UserService service = new UserService(repository, new PasswordHasher());

        assertEquals("OFFLINE", service.register("alice", "secret123", "Alice").status());
        User stored = repository.findByUsername("alice").orElseThrow();
        assertNotEquals("secret123", stored.passwordHash());
        assertEquals("ONLINE", service.authenticate("alice", "secret123").status());
        assertThrows(AuthenticationException.class,
                () -> service.authenticate("alice", "wrong-password"));
        assertThrows(DuplicateUsernameException.class,
                () -> service.register("alice", "another", "Duplicate"));
    }
}

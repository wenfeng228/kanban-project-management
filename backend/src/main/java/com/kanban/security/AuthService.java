package com.kanban.security;

import com.kanban.persistence.UserEntity;
import com.kanban.persistence.UserRepository;
import com.kanban.support.DomainException;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final JwtService jwt;

    public AuthService(UserRepository users, PasswordEncoder passwords, JwtService jwt) {
        this.users = users;
        this.passwords = passwords;
        this.jwt = jwt;
    }

    @Transactional
    public UserEntity initializeOwner(String username, String password) {
        String normalized = validateCredentials(username, password);
        if (users.existsBySingletonMarker((byte) 1)) {
            throw DomainException.setupComplete();
        }
        // The unique singleton marker resolves concurrent setup requests at the database boundary.
        return users.saveAndFlush(new UserEntity(normalized, passwords.encode(password)));
    }

    @Transactional(readOnly = true)
    public JwtService.IssuedToken login(String username, String password) {
        String normalized = validateCredentials(username, password);
        UserEntity owner = users.findByUsername(normalized).orElse(null);
        if (owner == null || !passwords.matches(password, owner.getPasswordHash())) {
            throw DomainException.invalidCredentials();
        }
        return jwt.issue(new OwnerPrincipal(owner.getId(), owner.getUsername()));
    }

    private String validateCredentials(String username, String password) {
        if (username == null || username.isBlank()) {
            throw DomainException.validation("username", "must be 3 to 64 characters");
        }
        String normalized = username.trim();
        if (normalized.length() < 3 || normalized.length() > 64) {
            throw DomainException.validation("username", "must be 3 to 64 characters");
        }
        if (password == null || password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw DomainException.validation("password", "must be at least 8 characters and at most 72 UTF-8 bytes");
        }
        return normalized;
    }
}

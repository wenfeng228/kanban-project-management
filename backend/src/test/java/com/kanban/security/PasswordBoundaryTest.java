package com.kanban.security;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.kanban.persistence.UserRepository;
import com.kanban.support.DomainException;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordBoundaryTest {
    @Test
    void rejectsPasswordsThatExceedBcryptByteLimitBeforeEncoding() {
        var users = mock(UserRepository.class);
        var encoder = mock(PasswordEncoder.class);
        var service = new AuthService(users, encoder, mock(JwtService.class));
        for (String input : new String[]{"x".repeat(73), "\u20AC".repeat(25)}) {
            assertEquals(DomainException.Code.VALIDATION_ERROR,
                    assertThrows(DomainException.class,
                            () -> service.initializeOwner("owner", input)).code());
        }
        verifyNoInteractions(users, encoder);
    }
}

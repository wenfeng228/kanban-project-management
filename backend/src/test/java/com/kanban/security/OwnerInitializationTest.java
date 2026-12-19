package com.kanban.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kanban.KanbanApplication;
import com.kanban.persistence.UserEntity;
import com.kanban.persistence.UserRepository;
import com.kanban.support.DomainException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.testcontainers.containers.MySQLContainer;

class OwnerInitializationTest {
    @Test
    void concurrentSetupCommitsOneOwnerAndCannotReplaceCredentials() throws Exception {
        try (MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4.7").withDatabaseName("owner_test")) {
            mysql.start();
            Map<String, Object> properties = Map.ofEntries(
                    Map.entry("DB_HOST", mysql.getHost()),
                    Map.entry("DB_PORT", mysql.getMappedPort(3306)),
                    Map.entry("DB_NAME", mysql.getDatabaseName()),
                    Map.entry("DB_RUNTIME_USER", mysql.getUsername()),
                    Map.entry("DB_RUNTIME_PASSWORD", mysql.getPassword()),
                    Map.entry("DB_MIGRATION_USER", mysql.getUsername()),
                    Map.entry("DB_MIGRATION_PASSWORD", mysql.getPassword()),
                    Map.entry("SERVER_ADDRESS", "127.0.0.1"),
                    Map.entry("SERVER_PORT", "0"),
                    Map.entry("JWT_SECRET", Base64.getEncoder().encodeToString(new byte[32])),
                    Map.entry("CORS_ALLOWED_ORIGIN", "http://127.0.0.1:3000"));
            try (var context = new SpringApplicationBuilder(KanbanApplication.class)
                    .web(WebApplicationType.NONE).profiles("test").properties(properties).run()) {
                AuthService auth = context.getBean(AuthService.class);
                UserRepository users = context.getBean(UserRepository.class);
                PasswordEncoder encoder = context.getBean(PasswordEncoder.class);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                try (var pool = Executors.newFixedThreadPool(2)) {
                    List<Future<Object>> futures = new ArrayList<>();
                    for (String password : List.of("first-password", "other-password")) {
                        Callable<Object> setup = () -> {
                            ready.countDown();
                            start.await();
                            try {
                                return auth.initializeOwner("  owner  ", password);
                            } catch (DomainException | DataIntegrityViolationException exception) {
                                return exception;
                            }
                        };
                        futures.add(pool.submit(setup));
                    }
                    ready.await();
                    start.countDown();
                    Object first = futures.get(0).get();
                    Object second = futures.get(1).get();
                    assertEquals(1, List.of(first, second).stream().filter(UserEntity.class::isInstance).count());
                    assertEquals(1, users.count());
                    UserEntity stored = users.findByUsername("owner").orElseThrow();
                    assertNotEquals("first-password", stored.getPasswordHash());
                    assertNotEquals("other-password", stored.getPasswordHash());
                    boolean firstWon = encoder.matches("first-password", stored.getPasswordHash());
                    assertTrue(firstWon || encoder.matches("other-password", stored.getPasswordHash()));
                    assertFalse(encoder.matches(firstWon ? "other-password" : "first-password",
                            stored.getPasswordHash()));
                    assertEquals(DomainException.Code.SETUP_COMPLETE,
                            assertThrows(DomainException.class,
                                    () -> auth.initializeOwner("replacement", "replacement-password")).code());
                    assertEquals(1, users.count());
                    assertEquals(stored.getPasswordHash(), users.findByUsername("owner").orElseThrow().getPasswordHash());
                }
            }
        }
    }
}

package com.kanban.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kanban.KanbanApplication;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class MigrationIntegrityTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4.7")
            .withDatabaseName("kanban_test");

    @Test
    void migrationIsRepeatableAndEnforcesOwnerSingleton() throws SQLException {
        Flyway flyway = Flyway.configure()
                .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
                .load();
        assertEquals(2, flyway.migrate().migrationsExecuted);
        assertEquals(0, flyway.migrate().migrationsExecuted);
        assertThrows(FlywayException.class, () -> Flyway.configure()
                .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword() + "-invalid")
                .load().migrate());

        String runtimeUser = "kanban_runtime_test";
        String runtimePassword = UUID.randomUUID().toString().replace("-", "");
        try (Connection root = DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword());
             Statement statement = root.createStatement()) {
            statement.executeUpdate("CREATE USER '" + runtimeUser + "'@'%' IDENTIFIED BY '" + runtimePassword + "'");
            statement.executeUpdate("GRANT SELECT, INSERT, UPDATE, DELETE ON `kanban_test`.* TO '"
                    + runtimeUser + "'@'%'");
        }

        long boardId;
        long listId;
        try (Connection connection = DriverManager.getConnection(
                mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
             Statement statement = connection.createStatement()) {
            try (var tables = connection.getMetaData().getTables(null, null, "%", new String[] {"TABLE"})) {
                int applicationTables = 0;
                while (tables.next()) {
                    if (java.util.Set.of("users", "projects", "boards", "board_lists", "cards")
                            .contains(tables.getString("TABLE_NAME"))) {
                        applicationTables++;
                    }
                }
                assertEquals(5, applicationTables);
            }
            statement.executeUpdate("INSERT INTO users (singleton_marker, username, password_hash, created_at) "
                    + "VALUES (1, 'first', 'test-hash', NOW(6))");
            assertThrows(SQLException.class, () -> statement.executeUpdate(
                    "INSERT INTO users (singleton_marker, username, password_hash, created_at) "
                            + "VALUES (1, 'second', 'test-hash', NOW(6))"));
            assertThrows(SQLException.class, () -> statement.executeUpdate(
                    "INSERT INTO users (singleton_marker, username, password_hash, created_at) "
                            + "VALUES (2, 'third', 'test-hash', NOW(6))"));
            statement.executeUpdate("INSERT INTO projects (owner_id, name, created_at, updated_at) "
                    + "SELECT id, 'one', NOW(6), NOW(6) FROM users WHERE username = 'first'");
            statement.executeUpdate("INSERT INTO boards (project_id) SELECT id FROM projects WHERE name = 'one'");
            assertThrows(SQLException.class, () -> statement.executeUpdate(
                    "INSERT INTO boards (project_id) SELECT id FROM projects WHERE name = 'one'"));
            statement.executeUpdate("INSERT INTO board_lists (board_id, name, position) "
                    + "SELECT id, 'To Do', 0 FROM boards");
            statement.executeUpdate("INSERT INTO cards (list_id, title, position, created_at, updated_at) "
                    + "SELECT id, 'task', 0, NOW(6), NOW(6) FROM board_lists");
            assertThrows(SQLException.class, () -> statement.executeUpdate(
                    "INSERT INTO cards (list_id, title, position, created_at, updated_at) "
                            + "VALUES (9223372036854775807, 'orphan', 0, NOW(6), NOW(6))"));
            try (var rows = statement.executeQuery("SELECT b.id, l.id FROM boards b JOIN board_lists l ON l.board_id=b.id")) {
                rows.next();
                boardId = rows.getLong(1);
                listId = rows.getLong(2);
            }
        }

        Map<String, Object> properties = new HashMap<>();
        properties.put("DB_HOST", mysql.getHost());
        properties.put("DB_PORT", mysql.getMappedPort(3306));
        properties.put("DB_NAME", mysql.getDatabaseName());
        properties.put("DB_RUNTIME_USER", runtimeUser);
        properties.put("DB_RUNTIME_PASSWORD", runtimePassword);
        properties.put("DB_MIGRATION_USER", mysql.getUsername());
        properties.put("DB_MIGRATION_PASSWORD", mysql.getPassword());
        properties.put("SERVER_ADDRESS", "127.0.0.1");
        properties.put("SERVER_PORT", "0");
        properties.put("JWT_SECRET", java.util.Base64.getEncoder().encodeToString(new byte[32]));
        properties.put("CORS_ALLOWED_ORIGIN", "http://127.0.0.1:3000");
        properties.put("spring.datasource.url", mysql.getJdbcUrl());
        properties.put("spring.datasource.username", runtimeUser);
        properties.put("spring.datasource.password", runtimePassword);
        properties.put("spring.flyway.url", mysql.getJdbcUrl());
        properties.put("spring.flyway.user", mysql.getUsername());
        properties.put("spring.flyway.password", mysql.getPassword());
        properties.put("spring.jpa.hibernate.ddl-auto", "validate");
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(KanbanApplication.class)
                .web(WebApplicationType.NONE).profiles("test").properties(properties).run()) {
            assertNotNull(context.getBean(UserRepository.class).findByUsername("first").orElse(null));
            try (Connection migration = context.getBean(Flyway.class).getConfiguration()
                    .getDataSource().getConnection();
                 Statement statement = migration.createStatement();
                 var rows = statement.executeQuery("SELECT CURRENT_USER()")) {
                rows.next();
                assertEquals(mysql.getUsername() + "@%", rows.getString(1));
            }
            try (Connection runtime = context.getBean(DataSource.class).getConnection();
                 Statement statement = runtime.createStatement()) {
                try (var rows = statement.executeQuery("SELECT CURRENT_USER()")) {
                    rows.next();
                    assertEquals(runtimeUser + "@%", rows.getString(1));
                }
                assertThrows(SQLException.class, () -> statement.executeUpdate("CREATE TABLE forbidden_table(id INT)"));
                assertThrows(SQLException.class, () -> statement.executeUpdate("CREATE USER 'forbidden_probe'@'%'"));
            }
            TransactionTemplate transactions = context.getBean(TransactionTemplate.class);
            transactions.executeWithoutResult(status -> {
                assertNotNull(context.getBean(BoardRepository.class).lockById(boardId).orElse(null));
                assertNotNull(context.getBean(BoardListRepository.class).lockById(listId).orElse(null));
            });
        }
        try (Connection connection = DriverManager.getConnection(
                mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM projects WHERE name = 'one'");
            try (var rows = statement.executeQuery(
                    "SELECT (SELECT COUNT(*) FROM boards) + (SELECT COUNT(*) FROM board_lists) + (SELECT COUNT(*) FROM cards)")) {
                rows.next();
                assertEquals(0, rows.getLong(1));
            }
            statement.executeUpdate("ALTER TABLE cards DROP COLUMN title");
        }
        Exception validationFailure = assertThrows(Exception.class,
                () -> new SpringApplicationBuilder(KanbanApplication.class)
                        .web(WebApplicationType.NONE).profiles("test").properties(properties).run());
        Throwable cause = validationFailure;
        boolean schemaValidationFailed = false;
        while (cause != null) {
            schemaValidationFailed |= String.valueOf(cause.getMessage()).contains("Schema-validation");
            cause = cause.getCause();
        }
        assertTrue(schemaValidationFailed, "missing mapped column must block Hibernate startup");
    }

    @Test
    void insufficientMigrationPrivilegesPreventSchemaCreation() throws SQLException {
        String schema = "restricted_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String user = "dml_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String password = UUID.randomUUID().toString().replace("-", "");
        try (Connection root = DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword());
             Statement statement = root.createStatement()) {
            statement.executeUpdate("CREATE DATABASE `" + schema + "`");
            statement.executeUpdate("CREATE USER '" + user + "'@'%' IDENTIFIED BY '" + password + "'");
            statement.executeUpdate("GRANT SELECT, INSERT, UPDATE, DELETE ON `" + schema + "`.* TO '"
                    + user + "'@'%'");
        }
        String url = mysql.getJdbcUrl().replace("/" + mysql.getDatabaseName(), "/" + schema);
        assertThrows(FlywayException.class, () -> Flyway.configure()
                .dataSource(url, user, password).load().migrate());
    }
}

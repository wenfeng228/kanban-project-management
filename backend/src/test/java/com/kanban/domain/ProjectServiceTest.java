package com.kanban.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.kanban.persistence.BoardListRepository;
import com.kanban.persistence.BoardRepository;
import com.kanban.persistence.CardRepository;
import com.kanban.security.AuthService;
import com.kanban.support.DomainException;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ProjectServiceTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4.7").withDatabaseName("project_test");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("spring.flyway.url", mysql::getJdbcUrl);
        registry.add("spring.flyway.user", mysql::getUsername);
        registry.add("spring.flyway.password", mysql::getPassword);
        registry.add("server.address", () -> "127.0.0.1");
        registry.add("server.port", () -> 0);
        registry.add("kanban.jwt-secret", () -> Base64.getEncoder().encodeToString(new byte[32]));
        registry.add("kanban.cors-origin", () -> "http://127.0.0.1:3000");
    }

    @Autowired AuthService auth;
    @Autowired ProjectService projects;
    @Autowired BoardRepository boards;
    @Autowired BoardListRepository lists;
    @Autowired CardRepository cards;

    @Test
    void projectDefaultsOwnerScopeAndCascadeArePersistent() {
        Long owner = auth.initializeOwner("owner", "strong-password").getId();
        Long id = projects.createProject(owner, "  New project ").id();
        assertEquals("New project", projects.getProject(owner, id).name());
        var board = projects.getBoard(owner, id);
        assertEquals(1, boards.count());
        assertEquals(List.of("To Do", "In Progress", "Done"), board.lists().stream().map(ProjectService.ListView::name).toList());
        assertEquals(List.of(0, 1, 2), board.lists().stream().map(ProjectService.ListView::position).toList());
        assertEquals(1, projects.listProjects(owner).size());
        assertEquals("Renamed", projects.renameProject(owner, id, "Renamed").name());
        assertEquals(DomainException.Code.NOT_FOUND,
                assertThrows(DomainException.class, () -> projects.getBoard(owner + 1, id)).code());
        assertEquals(DomainException.Code.VALIDATION_ERROR,
                assertThrows(DomainException.class, () -> projects.createProject(owner, " ")).code());
        assertEquals(1, projects.listProjects(owner).size());
        projects.deleteProject(owner, id);
        assertEquals(0, boards.count());
        assertEquals(0, lists.count());
        assertEquals(0, cards.count());
        assertEquals(List.of(), projects.listProjects(owner));
    }
}

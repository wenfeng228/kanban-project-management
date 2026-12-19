package com.kanban.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.kanban.persistence.CardRepository;
import com.kanban.security.AuthService;
import com.kanban.support.DomainException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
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
class ListOrderingTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4.7").withDatabaseName("list_test");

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
    @Autowired ListService lists;
    @Autowired CardService cards;
    @Autowired CardRepository cardRepository;

    @Test
    void reorderRequiresExactPermutationAndDeletionClosesGap() {
        Long owner = auth.initializeOwner("owner", "strong-password").getId();
        Long project = projects.createProject(owner, "Lists").id();
        Long boardId = projects.getBoard(owner, project).id();
        Long added = lists.createList(owner, boardId, "Extra").id();
        assertEquals(3, lists.renameList(owner, added, "Archive").position());
        cards.createCard(owner, added, "Contained", null);
        List<Long> ids = new ArrayList<>(projects.getBoard(owner, project).lists().stream().map(ProjectService.ListView::id).toList());
        Collections.reverse(ids);
        var reordered = lists.reorderLists(owner, boardId, ids);
        assertEquals(ids, reordered.lists().stream().map(ProjectService.ListView::id).toList());
        assertEquals(List.of(0, 1, 2, 3), reordered.lists().stream().map(ProjectService.ListView::position).toList());
        assertEquals(DomainException.Code.VALIDATION_ERROR,
                assertThrows(DomainException.class, () -> lists.reorderLists(owner, boardId, List.of(added, added))).code());
        assertEquals(reordered, projects.getBoard(owner, project));
        Long otherProject = projects.createProject(owner, "Other").id();
        Long foreignList = projects.getBoard(owner, otherProject).lists().get(0).id();
        List<Long> foreignOrder = new ArrayList<>(ids);
        foreignOrder.set(0, foreignList);
        assertEquals(DomainException.Code.VALIDATION_ERROR,
                assertThrows(DomainException.class, () -> lists.reorderLists(owner, boardId, foreignOrder)).code());
        lists.deleteList(owner, added);
        assertEquals(0, cardRepository.count());
        assertEquals(List.of(0, 1, 2), projects.getBoard(owner, project).lists().stream().map(ProjectService.ListView::position).toList());
    }

}

package com.kanban.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
class CardMovementTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4.7").withDatabaseName("card_test");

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
    @Autowired CardService cards;

    @Test
    void sameAndCrossListMovesNormalizePositionsAndRejectCrossBoard() {
        Long owner = auth.initializeOwner("owner", "strong-password").getId();
        Long project = projects.createProject(owner, "Cards").id();
        var initial = projects.getBoard(owner, project);
        Long source = initial.lists().get(0).id();
        Long target = initial.lists().get(1).id();
        Long first = cards.createCard(owner, source, "First", "Description").id();
        Long second = cards.createCard(owner, source, "Second", null).id();
        Long fourth = cards.createCard(owner, source, "Fourth", null).id();
        Long third = cards.createCard(owner, target, "Third", null).id();
        var same = cards.moveCard(owner, first, source, 2);
        assertEquals(List.of(second, fourth, first), same.sourceList().cards().stream().map(ProjectService.CardView::id).toList());
        assertEquals(same.sourceList(), same.destinationList());
        assertEquals(List.of(second, first, fourth), cards.moveCard(owner, first, source, 1)
                .sourceList().cards().stream().map(ProjectService.CardView::id).toList());
        assertEquals(List.of(second, first, fourth), cards.moveCard(owner, first, source, 1)
                .sourceList().cards().stream().map(ProjectService.CardView::id).toList());
        var cross = cards.moveCard(owner, second, target, 1);
        assertEquals(List.of(first, fourth), cross.sourceList().cards().stream().map(ProjectService.CardView::id).toList());
        assertEquals(List.of(third, second), cross.destinationList().cards().stream().map(ProjectService.CardView::id).toList());
        assertEquals(List.of(0, 1), cross.destinationList().cards().stream().map(ProjectService.CardView::position).toList());
        assertNull(cards.updateCard(owner, second, false, null, true, null).description());
        assertEquals("Renamed", cards.updateCard(owner, second, true, " Renamed ", false, null).title());
        assertEquals(DomainException.Code.VALIDATION_ERROR,
                assertThrows(DomainException.class, () -> cards.updateCard(owner, second, false, null, false, null)).code());
        assertEquals(DomainException.Code.VALIDATION_ERROR,
                assertThrows(DomainException.class, () -> cards.moveCard(owner, first, target, 99)).code());
        Long otherProject = projects.createProject(owner, "Other").id();
        Long otherList = projects.getBoard(owner, otherProject).lists().get(0).id();
        var before = projects.getBoard(owner, project);
        assertEquals(DomainException.Code.CROSS_BOARD_MOVE,
                assertThrows(DomainException.class, () -> cards.moveCard(owner, first, otherList, 0)).code());
        assertEquals(before, projects.getBoard(owner, project));
        cards.deleteCard(owner, third);
        assertEquals(List.of(0), projects.getBoard(owner, project).lists().get(1).cards().stream()
                .map(ProjectService.CardView::position).toList());
    }
}

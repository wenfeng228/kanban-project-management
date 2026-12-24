package com.kanban.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kanban.domain.CardService;
import com.kanban.domain.ListService;
import com.kanban.domain.ProjectService;
import com.kanban.security.AuthService;
import com.kanban.support.DomainException;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class TransactionConcurrencyIT {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4.7")
            .withDatabaseName("concurrency_test");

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

    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired AuthService auth;
    @Autowired ProjectService projects;
    @Autowired ListService lists;
    @Autowired CardService cards;
    @Autowired CardRepository cardRepository;
    @Autowired BoardListRepository listRepository;
    @Autowired UserRepository users;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void movingCardBeforeDeletingItsSourceListPreservesTheCommittedMove() throws Exception {
        Long owner = ownerId();
        Long project = projects.createProject(owner, "Move before delete").id();
        var board = projects.getBoard(owner, project);
        Long source = board.lists().get(0).id();
        Long destination = board.lists().get(1).id();
        Long cardId = cards.createCard(owner, source, "Preserve", null).id();
        CountDownLatch moved = new CountDownLatch(1);
        CountDownLatch releaseMove = new CountDownLatch(1);

        try (var pool = Executors.newFixedThreadPool(2)) {
            Future<?> move = pool.submit(() -> {
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    cards.moveCard(owner, cardId, destination, 0);
                    moved.countDown();
                    try {
                        if (!releaseMove.await(15, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("timed out waiting to commit move");
                        }
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                    }
                });
            });
            try {
                assertTrue(moved.await(15, TimeUnit.SECONDS));
                Future<?> deletion = pool.submit(() -> lists.deleteList(owner, source));
                Thread.sleep(1000);
                releaseMove.countDown();
                move.get(20, TimeUnit.SECONDS);
                deletion.get(20, TimeUnit.SECONDS);
            } finally {
                releaseMove.countDown();
            }
        }

        var committed = projects.getBoard(owner, project);
        assertTrue(committed.lists().stream().noneMatch(list -> list.id().equals(source)));
        assertEquals(List.of(cardId), committed.lists().stream()
                .filter(list -> list.id().equals(destination))
                .flatMap(list -> list.cards().stream())
                .map(ProjectService.CardView::id).toList());
        assertEquals(destination, cardRepository.findById(cardId).orElseThrow().getBoardList().getId());
        assertContiguous(committed);
    }

    @Test
    void parallelOrderingAndFailedMovesLeaveContiguousCommittedState() throws Exception {
        Long owner = ownerId();
        Long project = projects.createProject(owner, "Parallel").id();
        Long boardId = projects.getBoard(owner, project).id();
        CountDownLatch ready = new CountDownLatch(4);
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(4)) {
            List<Future<Object>> writes = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                final int index = i;
                writes.add(pool.submit(() -> {
                    ready.countDown(); start.await();
                    try { return lists.createList(owner, boardId, "Extra " + index); }
                    catch (DomainException | DataAccessException exception) { return exception; }
                }));
            }
            ready.await(); start.countDown();
            int success = 0;
            for (Future<Object> write : writes) {
                Object result = write.get();
                if (result instanceof ProjectService.ListView) success++;
                else assertTrue(result instanceof DomainException || result instanceof DataAccessException);
            }
            ProjectService.BoardView board = projects.getBoard(owner, project);
            assertEquals(3 + success, board.lists().size());
            assertContiguous(board);
        }

        List<Long> currentIds = projects.getBoard(owner, project).lists().stream()
                .map(ProjectService.ListView::id).toList();
        Long deletedList = currentIds.getLast();
        CountDownLatch listReady = new CountDownLatch(3);
        CountDownLatch listStart = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(3)) {
            Future<Object> created = pool.submit(() -> {
                listReady.countDown(); listStart.await();
                try { return lists.createList(owner, boardId, "Parallel append"); }
                catch (DomainException | DataAccessException exception) { return exception; }
            });
            Future<Object> deleted = pool.submit(() -> {
                listReady.countDown(); listStart.await();
                try { lists.deleteList(owner, deletedList); return "deleted"; }
                catch (DomainException | DataAccessException exception) { return exception; }
            });
            Future<Object> reordered = pool.submit(() -> {
                listReady.countDown(); listStart.await();
                try { return lists.reorderLists(owner, boardId, currentIds.reversed()); }
                catch (DomainException | DataAccessException exception) { return exception; }
            });
            listReady.await(); listStart.countDown();
            assertTrue(created.get() instanceof ProjectService.ListView);
            assertEquals("deleted", deleted.get());
            Object reorderResult = reordered.get();
            assertTrue(reorderResult instanceof ProjectService.BoardView
                    || reorderResult instanceof DomainException
                    || reorderResult instanceof DataAccessException);
        }
        assertContiguous(projects.getBoard(owner, project));

        ProjectService.BoardView board = projects.getBoard(owner, project);
        Long source = board.lists().get(0).id();
        Long target = board.lists().get(1).id();
        Long first = cards.createCard(owner, source, "First", null).id();
        Long second = cards.createCard(owner, source, "Second", null).id();
        Long opposite = cards.createCard(owner, target, "Opposite", null).id();
        CountDownLatch cardReady = new CountDownLatch(2);
        CountDownLatch cardStart = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Future<Object> one = pool.submit(() -> {
                cardReady.countDown(); cardStart.await();
                try { return cards.moveCard(owner, first, target, 0); }
                catch (DomainException | DataAccessException exception) { return exception; }
            });
            Future<Object> two = pool.submit(() -> {
                cardReady.countDown(); cardStart.await();
                try { return cards.moveCard(owner, opposite, source, 0); }
                catch (DomainException | DataAccessException exception) { return exception; }
            });
            cardReady.await(); cardStart.countDown();
            assertTrue(one.get() instanceof ProjectService.MoveView);
            assertTrue(two.get() instanceof ProjectService.MoveView);
        }
        assertContiguous(projects.getBoard(owner, project));
        assertEquals(3, projects.getBoard(owner, project).lists().stream()
                .mapToInt(list -> list.cards().size()).sum());

        var before = projects.getBoard(owner, project);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        assertThrows(IllegalStateException.class, () -> transaction.execute(status -> {
            cards.moveCard(owner, second, target, 0);
            throw new IllegalStateException("rollback probe");
        }));
        assertEquals(before, projects.getBoard(owner, project));
        assertEquals(DomainException.Code.VALIDATION_ERROR,
                assertThrows(DomainException.class, () -> cards.moveCard(owner, second, target, 999)).code());
        assertEquals(before, projects.getBoard(owner, project));
        assertContiguous(projects.getBoard(owner, project));
    }

    @Test
    void boardReadHasFixedQueryCostAndKeepsEmptyLists() {
        Long owner = ownerId();
        Long project = projects.createProject(owner, "Read budget").id();
        var initial = projects.getBoard(owner, project);
        Long first = initial.lists().getFirst().id();
        cards.createCard(owner, first, "A", null);
        cards.createCard(owner, first, "B", null);
        var small = readCost(owner, project);
        for (int i = 0; i < 20; i++) {
            var list = lists.createList(owner, initial.id(), "Lane " + i);
            cards.createCard(owner, list.id(), "Task " + i, null);
        }
        var large = readCost(owner, project);
        assertEquals(small, large, "Adding lists must not add SQL statements");
        assertTrue(large <= 2, "Expected at most two statements, got " + large);
        var board = projects.getBoard(owner, project);
        assertContiguous(board);
        assertEquals(23, board.lists().size());
        assertEquals(List.of("A", "B"), board.lists().getFirst().cards().stream()
                .map(ProjectService.CardView::title).toList());
        assertTrue(board.lists().get(1).cards().isEmpty());
        assertEquals("Task 19", board.lists().getLast().cards().getFirst().title());
    }

    private long readCost(Long owner, Long project) {
        var stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean enabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        try {
            long before = stats.getPrepareStatementCount();
            projects.getBoard(owner, project);
            return stats.getPrepareStatementCount() - before;
        } finally {
            stats.setStatisticsEnabled(enabled);
        }
    }

    @Test
    void renamingFromAnOlderSnapshotDoesNotUndoReordering() {
        Long owner = ownerId();
        Long project = projects.createProject(owner, "Concurrent rename").id();
        var board = projects.getBoard(owner, project);
        Long first = board.lists().getFirst().id();
        var reversed = board.lists().reversed().stream().map(ProjectService.ListView::id).toList();
        var other = new TransactionTemplate(transactionManager);
        other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertEquals(0, listRepository.findById(first).orElseThrow().getPosition());
            other.executeWithoutResult(inner -> lists.reorderLists(owner, board.id(), reversed));
            lists.renameList(owner, first, "Inbox");
        });
        var result = projects.getBoard(owner, project);
        assertEquals(reversed, result.lists().stream().map(ProjectService.ListView::id).toList());
        assertEquals("Inbox", result.lists().getLast().name());
        assertContiguous(result);
    }

    @Test
    void independentWritersCannotClaimTheSameLastSlot() throws Exception {
        Long owner = ownerId();
        Long project = projects.createProject(owner, "Capacity").id();
        var lanes = projects.getBoard(owner, project).lists();
        Long left = lanes.get(0).id();
        Long right = lanes.get(1).id();
        Long review = lanes.get(2).id();
        Long a = cards.createCard(owner, left, "A", null).id();
        Long b = cards.createCard(owner, right, "B", null).id();
        lists.changeLimit(owner, review, 1);
        var start = new java.util.concurrent.CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<Boolean>> results = new ArrayList<>();
            for (long id : List.of(a, b)) {
                results.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        cards.moveCard(owner, id, review, 0);
                        return true;
                    } catch (DomainException error) {
                        assertEquals(DomainException.Code.WIP_LIMIT, error.code());
                        return false;
                    }
                }));
            }
            int accepted = 0;
            for (var result : results) {
                if (result.get(10, TimeUnit.SECONDS)) accepted++;
            }
            assertEquals(1, accepted);
        }
        var board = projects.getBoard(owner, project);
        assertContiguous(board);
        assertEquals(2, board.lists().stream().mapToInt(lane -> lane.cards().size()).sum());
        assertEquals(1, board.lists().getLast().cards().size());
    }

    @Test
    void orderingWithinAFullListDoesNotResetAgeOrConsumeCapacity() {
        Long owner = ownerId();
        Long project = projects.createProject(owner, "Aging").id();
        Long list = projects.getBoard(owner, project).lists().getFirst().id();
        Long id = cards.createCard(owner, list, "Review", null).id();
        cards.createCard(owner, list, "Release", null);
        lists.changeLimit(owner, list, 2);
        var entered = cards.getCard(owner, id).enteredAt();
        cards.moveCard(owner, id, list, 1);
        assertEquals(entered, cards.getCard(owner, id).enteredAt());
        assertEquals(DomainException.Code.WIP_LIMIT,
                assertThrows(DomainException.class, () -> lists.changeLimit(owner, list, 1)).code());
        assertEquals(2, projects.getBoard(owner, project).lists().getFirst().wipLimit());
        lists.changeLimit(owner, list, null);
        assertEquals(2, cards.createCard(owner, list, "Next", null).position());
    }

    private Long ownerId() {
        return users.findByUsername("owner").map(UserEntity::getId)
                .orElseGet(() -> auth.initializeOwner("owner", "strong-password").getId());
    }

    private void assertContiguous(ProjectService.BoardView board) {
        HashSet<Long> ids = new HashSet<>();
        for (int listIndex = 0; listIndex < board.lists().size(); listIndex++) {
            var list = board.lists().get(listIndex);
            assertEquals(listIndex, list.position());
            for (int cardIndex = 0; cardIndex < list.cards().size(); cardIndex++) {
                var card = list.cards().get(cardIndex);
                assertEquals(cardIndex, card.position());
                assertEquals(list.id(), card.listId());
                assertTrue(ids.add(card.id()));
            }
        }
    }
}

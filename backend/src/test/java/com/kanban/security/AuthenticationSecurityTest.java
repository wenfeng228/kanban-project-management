package com.kanban.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.kanban.persistence.BoardEntity;
import com.kanban.persistence.BoardListEntity;
import com.kanban.persistence.BoardListRepository;
import com.kanban.persistence.BoardRepository;
import com.kanban.persistence.CardEntity;
import com.kanban.persistence.CardRepository;
import com.kanban.persistence.ProjectEntity;
import com.kanban.persistence.ProjectRepository;
import com.kanban.persistence.UserEntity;
import com.kanban.persistence.UserRepository;
import com.kanban.support.DomainException;
import com.kanban.support.RequestLoggingAspect;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.Optional;
import java.util.Base64;
import java.util.Date;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;

class AuthenticationSecurityTest {
    private final ProjectRepository projects = mock(ProjectRepository.class);
    private final BoardRepository boards = mock(BoardRepository.class);
    private final BoardListRepository lists = mock(BoardListRepository.class);
    private final CardRepository cards = mock(CardRepository.class);
    private OwnershipGuard guard;

    @BeforeEach
    void setUp() {
        guard = new OwnershipGuard(projects, boards, lists, cards);
    }

    @Test
    void everyResourceLookupIsOwnerScoped() {
        ProjectEntity project = mock(ProjectEntity.class);
        BoardEntity board = mock(BoardEntity.class);
        BoardListEntity list = mock(BoardListEntity.class);
        CardEntity card = mock(CardEntity.class);
        when(projects.findByIdAndOwner_Id(12L, 7L)).thenReturn(Optional.of(project));
        when(boards.findByIdAndProject_Owner_Id(13L, 7L)).thenReturn(Optional.of(board));
        when(lists.findByIdAndBoard_Project_Owner_Id(14L, 7L)).thenReturn(Optional.of(list));
        when(cards.findByIdAndBoardList_Board_Project_Owner_Id(15L, 7L)).thenReturn(Optional.of(card));

        assertSame(project, guard.requireProject(7L, 12L));
        assertSame(board, guard.requireBoard(7L, 13L));
        assertSame(list, guard.requireList(7L, 14L));
        assertSame(card, guard.requireCard(7L, 15L));
        assertEquals(DomainException.Code.NOT_FOUND,
                assertThrows(DomainException.class, () -> guard.requireProject(8L, 12L)).code());
        assertEquals(DomainException.Code.NOT_FOUND,
                assertThrows(DomainException.class, () -> guard.requireBoard(8L, 13L)).code());
        assertEquals(DomainException.Code.NOT_FOUND,
                assertThrows(DomainException.class, () -> guard.requireList(8L, 14L)).code());
        assertEquals(DomainException.Code.NOT_FOUND,
                assertThrows(DomainException.class, () -> guard.requireCard(8L, 15L)).code());
    }

    @Test
    void rejectsUnsafeIdsBeforeRepositoryAccess() {
        for (Long id : new Long[] {null, 0L, -1L, 9_007_199_254_740_992L}) {
            assertEquals(DomainException.Code.VALIDATION_ERROR,
                    assertThrows(DomainException.class, () -> guard.requireCard(7L, id)).code());
        }
        verifyNoInteractions(projects, boards, lists, cards);
    }

    @Test
    void requestLoggingExcludesBodyAndHeaders() throws Throwable {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/setup");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/auth/setup");
        request.setContent("private-body-marker".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        request.addHeader("X-Private", "private-header-marker");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        Logger logger = (Logger) LoggerFactory.getLogger(RequestLoggingAspect.class);
        ListAppender<ILoggingEvent> output = new ListAppender<>();
        output.start();
        logger.addAppender(output);
        try {
            ProceedingJoinPoint invocation = mock(ProceedingJoinPoint.class);
            when(invocation.proceed()).thenReturn(ResponseEntity.status(201).build());
            new RequestLoggingAspect().log(invocation);
            assertEquals(1, output.list.size());
            String line = output.list.getFirst().getFormattedMessage();
            assertTrue(line.contains("method=POST route=/api/auth/setup status=201 outcome=success durationMs="));
            assertFalse(line.contains("private-body-marker"));
            assertFalse(line.contains("private-header-marker"));
        } finally {
            logger.detachAppender(output);
            output.stop();
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void issuedTokenRequiresSignatureExpiryAndPersistedOwner() {
        UserRepository users = mock(UserRepository.class);
        UserEntity owner = mock(UserEntity.class);
        when(owner.getId()).thenReturn(7L);
        when(owner.getUsername()).thenReturn("owner");
        when(users.findById(7L)).thenReturn(Optional.of(owner));
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        JwtService jwt = new JwtService(secret, users);
        JwtService.IssuedToken issued = jwt.issue(new OwnerPrincipal(7L, "owner"));
        assertEquals(new OwnerPrincipal(7L, "owner"), jwt.verify(issued.token()));
        assertTrue(issued.expiresAt().isAfter(java.time.Instant.now().plusSeconds(3590)));
        assertEquals(DomainException.Code.UNAUTHENTICATED,
                assertThrows(DomainException.class,
                        () -> jwt.verify(issued.token() + "tampered")).code());

        String expired = Jwts.builder().subject("7")
                .issuedAt(new Date(System.currentTimeMillis() - 7_200_000L))
                .expiration(new Date(System.currentTimeMillis() - 3_600_000L))
                .signWith(Keys.hmacShaKeyFor(new byte[32]), Jwts.SIG.HS256).compact();
        assertEquals(DomainException.Code.UNAUTHENTICATED,
                assertThrows(DomainException.class, () -> jwt.verify(expired)).code());

        when(users.findById(7L)).thenReturn(Optional.empty());
        assertEquals(DomainException.Code.UNAUTHENTICATED,
                assertThrows(DomainException.class, () -> jwt.verify(issued.token())).code());
        assertThrows(IllegalStateException.class, () -> new JwtService("c2hvcnQ=", users));
    }
}

package com.kanban.domain;

import com.kanban.persistence.BoardEntity;
import com.kanban.persistence.BoardListEntity;
import com.kanban.persistence.BoardListRepository;
import com.kanban.persistence.BoardRepository;
import com.kanban.persistence.CardRepository;
import com.kanban.security.OwnershipGuard;
import com.kanban.support.DomainException;
import jakarta.persistence.EntityManager;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Service
public class ListService {
    private final BoardRepository boards;
    private final BoardListRepository lists;
    private final CardRepository cards;
    private final OwnershipGuard ownership;
    private final ProjectService projects;
    private final EntityManager entityManager;

    public ListService(BoardRepository boards, BoardListRepository lists, CardRepository cards,
                       OwnershipGuard ownership, ProjectService projects, EntityManager entityManager) {
        this.boards = boards;
        this.lists = lists;
        this.cards = cards;
        this.ownership = ownership;
        this.projects = projects;
        this.entityManager = entityManager;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectService.ListView createList(Long ownerId, Long boardId, String name) {
        String clean = ProjectService.validName(name);
        ownership.requireBoard(ownerId, boardId);
        BoardEntity board = lockOwnedBoard(ownerId, boardId);
        int position = lists.findByBoard_IdOrderByPositionAscIdAsc(boardId).size();
        BoardListEntity list = lists.saveAndFlush(new BoardListEntity(board, clean, position));
        return projects.listView(list);
    }

    @Transactional
    public ProjectService.ListView renameList(Long ownerId, Long listId, String name) {
        String clean = ProjectService.validName(name);
        BoardListEntity list = ownership.requireList(ownerId, listId);
        list.setName(clean);
        lists.flush();
        return projects.listView(list);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteList(Long ownerId, Long listId) {
        BoardListEntity initial = ownership.requireList(ownerId, listId);
        Long boardId = initial.getBoard().getId();
        lockOwnedBoard(ownerId, boardId);
        entityManager.clear();
        BoardListEntity list = lists.lockById(listId).orElseThrow(DomainException::notFound);
        if (!list.getBoard().getProject().getOwner().getId().equals(ownerId)) {
            throw DomainException.notFound();
        }
        if (!list.getBoard().getId().equals(boardId)) {
            throw DomainException.conflict();
        }
        for (var card : cards.findByBoardList_IdOrderByPositionAscIdAsc(listId)) {
            cards.delete(card);
        }
        cards.flush();
        lists.delete(list);
        lists.flush();
        normalize(lists.findByBoard_IdOrderByPositionAscIdAsc(boardId));
        lists.flush();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectService.BoardView reorderLists(Long ownerId, Long boardId, List<Long> orderedIds) {
        if (orderedIds == null
                || orderedIds.stream().anyMatch(id -> id == null || id <= 0 || id > 9_007_199_254_740_991L)
                || new HashSet<>(orderedIds).size() != orderedIds.size()) {
            throw DomainException.validation("listIds", "must be an exact board list permutation");
        }
        ownership.requireBoard(ownerId, boardId);
        BoardEntity board = lockOwnedBoard(ownerId, boardId);
        List<BoardListEntity> current = lists.findByBoard_IdOrderByPositionAscIdAsc(boardId);
        if (orderedIds.size() != current.size()) {
            throw DomainException.validation("listIds", "must be an exact board list permutation");
        }
        Map<Long, BoardListEntity> byId = current.stream()
                .collect(Collectors.toMap(BoardListEntity::getId, Function.identity()));
        if (!byId.keySet().equals(new HashSet<>(orderedIds))) {
            throw DomainException.validation("listIds", "must be an exact board list permutation");
        }
        for (int position = 0; position < orderedIds.size(); position++) {
            byId.get(orderedIds.get(position)).setPosition(position);
        }
        lists.flush();
        return projects.boardView(board);
    }

    private BoardEntity lockOwnedBoard(Long ownerId, Long boardId) {
        BoardEntity board = boards.lockById(boardId).orElseThrow(DomainException::notFound);
        if (!board.getProject().getOwner().getId().equals(ownerId)) {
            throw DomainException.notFound();
        }
        return board;
    }

    private void normalize(List<BoardListEntity> ordered) {
        for (int position = 0; position < ordered.size(); position++) {
            ordered.get(position).setPosition(position);
        }
    }
}

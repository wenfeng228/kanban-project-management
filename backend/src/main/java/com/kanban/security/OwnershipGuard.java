package com.kanban.security;

import com.kanban.persistence.BoardEntity;
import com.kanban.persistence.BoardListEntity;
import com.kanban.persistence.BoardListRepository;
import com.kanban.persistence.BoardRepository;
import com.kanban.persistence.CardEntity;
import com.kanban.persistence.CardRepository;
import com.kanban.persistence.ProjectEntity;
import com.kanban.persistence.ProjectRepository;
import com.kanban.support.DomainException;
import org.springframework.stereotype.Component;

@Component
public class OwnershipGuard {
    private static final long MAX_SAFE_ID = 9_007_199_254_740_991L;

    private final ProjectRepository projects;
    private final BoardRepository boards;
    private final BoardListRepository lists;
    private final CardRepository cards;

    public OwnershipGuard(ProjectRepository projects, BoardRepository boards,
                          BoardListRepository lists, CardRepository cards) {
        this.projects = projects;
        this.boards = boards;
        this.lists = lists;
        this.cards = cards;
    }

    public ProjectEntity requireProject(Long ownerId, Long projectId) {
        requireSafeId(projectId);
        return projects.findByIdAndOwner_Id(projectId, ownerId).orElseThrow(DomainException::notFound);
    }

    public BoardEntity requireBoard(Long ownerId, Long boardId) {
        requireSafeId(boardId);
        return boards.findByIdAndProject_Owner_Id(boardId, ownerId).orElseThrow(DomainException::notFound);
    }

    public BoardListEntity requireList(Long ownerId, Long listId) {
        requireSafeId(listId);
        return lists.findByIdAndBoard_Project_Owner_Id(listId, ownerId).orElseThrow(DomainException::notFound);
    }

    public CardEntity requireCard(Long ownerId, Long cardId) {
        requireSafeId(cardId);
        return cards.findByIdAndBoardList_Board_Project_Owner_Id(cardId, ownerId)
                .orElseThrow(DomainException::notFound);
    }

    public void requireSafeId(Long id) {
        if (id == null || id <= 0 || id > MAX_SAFE_ID) {
            throw DomainException.validation("id", "must be a positive safe integer");
        }
    }
}

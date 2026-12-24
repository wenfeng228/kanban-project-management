package com.kanban.domain;

import com.kanban.persistence.BoardEntity;
import com.kanban.persistence.BoardListEntity;
import com.kanban.persistence.BoardListRepository;
import com.kanban.persistence.BoardRepository;
import com.kanban.persistence.CardEntity;
import com.kanban.persistence.CardRepository;
import com.kanban.persistence.ProjectEntity;
import com.kanban.persistence.ProjectRepository;
import com.kanban.persistence.UserRepository;
import com.kanban.security.OwnershipGuard;
import com.kanban.support.DomainException;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {
    public record ProjectView(Long id, String name, Instant createdAt, Instant updatedAt) {
    }
    public record CardView(Long id, Long listId, String title, String description,
                           int position, Instant enteredAt, Instant createdAt, Instant updatedAt) {
    }
    public record ListView(Long id, Long boardId, String name, int position, Integer wipLimit, List<CardView> cards) {
    }
    public record BoardView(Long id, Long projectId, List<ListView> lists) {
    }
    public record MoveView(ListView sourceList, ListView destinationList) {
    }

    private final UserRepository users;
    private final ProjectRepository projects;
    private final BoardRepository boards;
    private final BoardListRepository lists;
    private final CardRepository cards;
    private final OwnershipGuard ownership;

    public ProjectService(UserRepository users, ProjectRepository projects, BoardRepository boards,
                          BoardListRepository lists, CardRepository cards, OwnershipGuard ownership) {
        this.users = users;
        this.projects = projects;
        this.boards = boards;
        this.lists = lists;
        this.cards = cards;
        this.ownership = ownership;
    }

    @Transactional(readOnly = true)
    public List<ProjectView> listProjects(Long ownerId) {
        return projects.findByOwner_IdOrderByCreatedAtAscIdAsc(ownerId).stream().map(this::projectView).toList();
    }

    @Transactional(readOnly = true)
    public ProjectView getProject(Long ownerId, Long projectId) {
        return projectView(ownership.requireProject(ownerId, projectId));
    }

    @Transactional
    public ProjectView createProject(Long ownerId, String name) {
        String clean = validName(name);
        var owner = users.findById(ownerId).orElseThrow(DomainException::unauthenticated);
        ProjectEntity project = projects.saveAndFlush(new ProjectEntity(owner, clean));
        BoardEntity board = boards.saveAndFlush(new BoardEntity(project));
        String[] defaults = {"To Do", "In Progress", "Done"};
        for (int position = 0; position < defaults.length; position++) {
            lists.save(new BoardListEntity(board, defaults[position], position));
        }
        lists.flush();
        return projectView(project);
    }

    @Transactional
    public ProjectView renameProject(Long ownerId, Long projectId, String name) {
        String clean = validName(name);
        ProjectEntity project = ownership.requireProject(ownerId, projectId);
        project.setName(clean);
        projects.flush();
        return projectView(project);
    }

    @Transactional
    public void deleteProject(Long ownerId, Long projectId) {
        ownership.requireProject(ownerId, projectId);
        if (projects.deleteOwnedById(projectId, ownerId) != 1) {
            throw DomainException.notFound();
        }
    }

    @Transactional(readOnly = true)
    public BoardView getBoard(Long ownerId, Long projectId) {
        ownership.requireSafeId(projectId);
        BoardEntity board = boards.findByProject_IdAndProject_Owner_Id(projectId, ownerId)
                .orElseThrow(DomainException::notFound);
        return boardView(board);
    }

    public BoardView boardView(BoardEntity board) {
        return new BoardView(board.getId(), board.getProject().getId(),
                lists.findWithCards(board.getId()).stream()
                        .map(list -> listView(list, list.getCards())).toList());
    }

    public ProjectView projectView(ProjectEntity project) {
        return new ProjectView(project.getId(), project.getName(), project.getCreatedAt(), project.getUpdatedAt());
    }

    public ListView listView(BoardListEntity list) {
        return listView(list, cards.findByBoardList_IdOrderByPositionAscIdAsc(list.getId()));
    }

    ListView listView(BoardListEntity list, List<CardEntity> ordered) {
        return new ListView(list.getId(), list.getBoard().getId(), list.getName(), list.getPosition(), list.getWipLimit(),
                ordered.stream().map(this::cardView).toList());
    }

    public CardView cardView(CardEntity card) {
        return new CardView(card.getId(), card.getBoardList().getId(), card.getTitle(), card.getDescription(),
                card.getPosition(), card.getEnteredAt(), card.getCreatedAt(), card.getUpdatedAt());
    }

    public static String validName(String name) {
        if (name == null || name.isBlank()) {
            throw DomainException.validation("name", "must be 1 to 120 characters");
        }
        String clean = name.trim();
        if (clean.length() > 120) {
            throw DomainException.validation("name", "must be 1 to 120 characters");
        }
        return clean;
    }
}

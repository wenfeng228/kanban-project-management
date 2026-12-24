package com.kanban.domain;

import com.kanban.persistence.BoardListEntity;
import com.kanban.persistence.BoardListRepository;
import com.kanban.persistence.CardEntity;
import com.kanban.persistence.CardRepository;
import com.kanban.security.OwnershipGuard;
import com.kanban.support.DomainException;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Service
public class CardService {
    private final BoardListRepository lists;
    private final CardRepository cards;
    private final OwnershipGuard ownership;
    private final ProjectService projects;
    private final EntityManager entityManager;

    public CardService(BoardListRepository lists, CardRepository cards, OwnershipGuard ownership,
                       ProjectService projects, EntityManager entityManager) {
        this.lists = lists;
        this.cards = cards;
        this.ownership = ownership;
        this.projects = projects;
        this.entityManager = entityManager;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectService.CardView createCard(Long ownerId, Long listId, String title, String description) {
        String clean = validTitle(title);
        validDescription(description);
        ownership.requireSafeId(listId);
        BoardListEntity list = lockOwnedList(ownerId, listId);
        int position = cards.countByBoardList_Id(listId);
        requireSpace(list, position);
        CardEntity card = cards.saveAndFlush(new CardEntity(list, clean, description, position));
        return projects.cardView(card);
    }

    @Transactional(readOnly = true)
    public ProjectService.CardView getCard(Long ownerId, Long cardId) {
        return projects.cardView(ownership.requireCard(ownerId, cardId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectService.CardView updateCard(Long ownerId, Long cardId, boolean titlePresent,
                                               String title, boolean descriptionPresent, String description) {
        if (!titlePresent && !descriptionPresent) {
            throw DomainException.validation("card", "at least one field is required");
        }
        String clean = titlePresent ? validTitle(title) : null;
        if (descriptionPresent) {
            validDescription(description);
        }
        Long sourceId = ownership.requireCard(ownerId, cardId).getBoardList().getId();
        lockOwnedList(ownerId, sourceId);
        entityManager.clear();
        CardEntity card = ownership.requireCard(ownerId, cardId);
        if (!card.getBoardList().getId().equals(sourceId)) {
            throw DomainException.conflict();
        }
        if (titlePresent) {
            card.setTitle(clean);
        }
        if (descriptionPresent) {
            card.setDescription(description);
        }
        cards.flush();
        return projects.cardView(card);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteCard(Long ownerId, Long cardId) {
        Long sourceId = ownership.requireCard(ownerId, cardId).getBoardList().getId();
        lockOwnedList(ownerId, sourceId);
        entityManager.clear();
        CardEntity card = ownership.requireCard(ownerId, cardId);
        if (!card.getBoardList().getId().equals(sourceId)) {
            throw DomainException.conflict();
        }
        cards.delete(card);
        cards.flush();
        normalize(cards.findByBoardList_IdOrderByPositionAscIdAsc(sourceId));
        cards.flush();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectService.MoveView moveCard(Long ownerId, Long cardId, Long targetListId,
                                            Integer targetPosition) {
        ownership.requireSafeId(targetListId);
        if (targetPosition == null || targetPosition < 0) {
            throw DomainException.validation("targetPosition", "outside the destination list");
        }
        CardEntity initial = ownership.requireCard(ownerId, cardId);
        BoardListEntity targetInitial = ownership.requireList(ownerId, targetListId);
        Long sourceId = initial.getBoardList().getId();
        if (!initial.getBoardList().getBoard().getId().equals(targetInitial.getBoard().getId())) {
            throw DomainException.crossBoardMove();
        }
        Long firstId = Math.min(sourceId, targetListId);
        Long secondId = Math.max(sourceId, targetListId);
        lockOwnedList(ownerId, firstId);
        if (!firstId.equals(secondId)) {
            lockOwnedList(ownerId, secondId);
        }
        entityManager.clear();
        CardEntity card = ownership.requireCard(ownerId, cardId);
        BoardListEntity target = ownership.requireList(ownerId, targetListId);
        if (!card.getBoardList().getId().equals(sourceId)) {
            throw DomainException.conflict();
        }
        if (!card.getBoardList().getBoard().getId().equals(target.getBoard().getId())) {
            throw DomainException.crossBoardMove();
        }
        List<CardEntity> sourceCards = new ArrayList<>(cards.findByBoardList_IdOrderByPositionAscIdAsc(sourceId));
        if (!sourceCards.removeIf(item -> item.getId().equals(cardId))) {
            throw DomainException.conflict();
        }
        if (sourceId.equals(targetListId)) {
            if (targetPosition > sourceCards.size()) {
                throw DomainException.validation("targetPosition", "outside the destination list");
            }
            sourceCards.add(targetPosition, card);
            normalize(sourceCards);
            cards.flush();
            ProjectService.ListView snapshot = projects.listView(target, sourceCards);
            return new ProjectService.MoveView(snapshot, snapshot);
        }
        List<CardEntity> destinationCards = new ArrayList<>(
                cards.findByBoardList_IdOrderByPositionAscIdAsc(targetListId));
        if (targetPosition > destinationCards.size()) {
            throw DomainException.validation("targetPosition", "outside the destination list");
        }
        BoardListEntity source = card.getBoardList();
        requireSpace(target, destinationCards.size());
        card.moveTo(target);
        destinationCards.add(targetPosition, card);
        normalize(sourceCards);
        normalize(destinationCards);
        cards.flush();
        return new ProjectService.MoveView(
                projects.listView(source, sourceCards), projects.listView(target, destinationCards));
    }

    // Evaluate admission only after acquiring the destination row lock.
    private static void requireSpace(BoardListEntity list, int count) {
        Integer limit = list.getWipLimit();
        if (limit != null && count >= limit) {
            throw DomainException.capacity(limit, count);
        }
    }

    private BoardListEntity lockOwnedList(Long ownerId, Long listId) {
        BoardListEntity list = lists.lockById(listId).orElseThrow(DomainException::notFound);
        if (!list.getBoard().getProject().getOwner().getId().equals(ownerId)) {
            throw DomainException.notFound();
        }
        return list;
    }

    private void normalize(List<CardEntity> ordered) {
        for (int position = 0; position < ordered.size(); position++) {
            ordered.get(position).setPosition(position);
        }
    }

    private String validTitle(String title) {
        if (title == null || title.isBlank()) {
            throw DomainException.validation("title", "must be 1 to 200 characters");
        }
        String clean = title.trim();
        if (clean.length() > 200) {
            throw DomainException.validation("title", "must be 1 to 200 characters");
        }
        return clean;
    }

    private void validDescription(String description) {
        if (description != null && description.length() > 5000) {
            throw DomainException.validation("description", "must be at most 5000 characters");
        }
    }
}

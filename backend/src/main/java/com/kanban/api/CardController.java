package com.kanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.kanban.domain.CardService;
import com.kanban.security.OwnerPrincipal;
import com.kanban.support.DomainException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CardController {
    private final CardService cards;
    private final ApiMapper mapper;

    public CardController(CardService cards, ApiMapper mapper) {
        this.cards = cards;
        this.mapper = mapper;
    }

    @PostMapping(value = "/api/lists/{id}/cards", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiDtos.Card> create(@AuthenticationPrincipal OwnerPrincipal owner,
                                                @PathVariable Long id,
                                                @Valid @RequestBody ApiDtos.CardCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toCard(
                cards.createCard(owner.ownerId(), id, request.title(), request.description())));
    }

    @GetMapping("/api/cards/{id}")
    public ApiDtos.Card get(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id) {
        return mapper.toCard(cards.getCard(owner.ownerId(), id));
    }

    @PatchMapping(value = "/api/cards/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiDtos.Card patch(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id,
                              @RequestBody ApiDtos.CardPatchRequest request) {
        JsonNode title = request.title();
        JsonNode description = request.description();
        if (title != null && !title.isTextual()) {
            throw DomainException.validation("title", "must be a string");
        }
        if (description != null && !description.isTextual() && !description.isNull()) {
            throw DomainException.validation("description", "must be a string or null");
        }
        return mapper.toCard(cards.updateCard(owner.ownerId(), id, title != null,
                title == null ? null : title.textValue(), description != null,
                description == null || description.isNull() ? null : description.textValue()));
    }

    @DeleteMapping("/api/cards/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id) {
        cards.deleteCard(owner.ownerId(), id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping(value = "/api/cards/{id}/move", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiDtos.MoveResult move(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id,
                                   @Valid @RequestBody ApiDtos.MoveRequest request) {
        return mapper.toMoveResult(cards.moveCard(owner.ownerId(), id,
                request.targetListId(), request.targetPosition()));
    }
}

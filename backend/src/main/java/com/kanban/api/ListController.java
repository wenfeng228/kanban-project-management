package com.kanban.api;

import com.kanban.domain.ListService;
import com.kanban.security.OwnerPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ListController {
    private final ListService lists;
    private final ApiMapper mapper;

    public ListController(ListService lists, ApiMapper mapper) {
        this.lists = lists;
        this.mapper = mapper;
    }

    @PostMapping(value = "/api/boards/{id}/lists", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiDtos.BoardList> create(@AuthenticationPrincipal OwnerPrincipal owner,
                                                     @PathVariable Long id,
                                                     @Valid @RequestBody ApiDtos.NameRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mapper.toBoardList(lists.createList(owner.ownerId(), id, request.name())));
    }

    @PatchMapping(value = "/api/lists/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiDtos.BoardList rename(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id,
                                    @Valid @RequestBody ApiDtos.NameRequest request) {
        return mapper.toBoardList(lists.renameList(owner.ownerId(), id, request.name()));
    }

    @PutMapping(value = "/api/lists/{id}/limit", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiDtos.BoardList limit(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id,
                                   @Valid @RequestBody ApiDtos.LimitRequest request) {
        return mapper.toBoardList(lists.changeLimit(owner.ownerId(), id, request.limit()));
    }

    @DeleteMapping("/api/lists/{id}/limit")
    public ApiDtos.BoardList removeLimit(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id) {
        return mapper.toBoardList(lists.changeLimit(owner.ownerId(), id, null));
    }

    @DeleteMapping("/api/lists/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id) {
        lists.deleteList(owner.ownerId(), id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping(value = "/api/boards/{id}/lists/order", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiDtos.Board reorder(@AuthenticationPrincipal OwnerPrincipal owner, @PathVariable Long id,
                                 @Valid @RequestBody ApiDtos.ListOrderRequest request) {
        return mapper.toBoard(lists.reorderLists(owner.ownerId(), id, request.listIds()));
    }
}

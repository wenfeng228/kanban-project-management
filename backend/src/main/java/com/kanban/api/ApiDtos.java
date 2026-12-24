package com.kanban.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import jakarta.validation.constraints.NotNull;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class ApiDtos {
    private static final long MAX_SAFE_ID = 9_007_199_254_740_991L;

    private ApiDtos() {
    }

    private static void requireWireId(Long id) {
        if (id == null || id <= 0 || id > MAX_SAFE_ID) {
            throw new IllegalStateException("Persisted ID is outside the JSON safe range");
        }
    }

    public static class StrictStringDeserializer extends StdDeserializer<String> {
        public StrictStringDeserializer() { super(String.class); }

        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (parser.currentToken() != JsonToken.VALUE_STRING) {
                throw JsonMappingException.from(parser, "Expected a JSON string");
            }
            return parser.getText();
        }
    }

    public record CredentialsRequest(@NotNull @JsonDeserialize(using = StrictStringDeserializer.class) String username,
                                     @NotNull @JsonDeserialize(using = StrictStringDeserializer.class) String password) {
    }

    public record NameRequest(@NotNull @JsonDeserialize(using = StrictStringDeserializer.class) String name) {
    }

    public record CardCreateRequest(@NotNull @JsonDeserialize(using = StrictStringDeserializer.class) String title,
                                    @JsonDeserialize(using = StrictStringDeserializer.class) String description) {
    }

    public record CardPatchRequest(JsonNode title, JsonNode description) {
    }

    public record ListOrderRequest(@NotNull List<Long> listIds) {
    }

    public record LimitRequest(@NotNull Integer limit) {}

    public record MoveRequest(@NotNull Long targetListId, @NotNull Integer targetPosition) {
    }

    public record Owner(Long id, String username, Instant createdAt) {
        public Owner { requireWireId(id); }
    }

    public record TokenResponse(String token, String tokenType, Instant expiresAt) {
    }

    public record Project(Long id, String name, Instant createdAt, Instant updatedAt) {
        public Project { requireWireId(id); }
    }

    public record Card(Long id, Long listId, String title, String description, int position, Instant enteredAt,
                       Instant createdAt, Instant updatedAt) {
        public Card { requireWireId(id); requireWireId(listId); }
    }

    public record BoardList(Long id, Long boardId, String name, int position, Integer wipLimit, List<Card> cards) {
        public BoardList { requireWireId(id); requireWireId(boardId); }
    }

    public record Board(Long id, Long projectId, List<BoardList> lists) {
        public Board { requireWireId(id); requireWireId(projectId); }
    }

    public record MoveResult(BoardList sourceList, BoardList destinationList) {
    }

    public record ErrorPayload(String code, String message, Map<String, String> details) {
    }

    public record ApiError(ErrorPayload error) {
    }
}

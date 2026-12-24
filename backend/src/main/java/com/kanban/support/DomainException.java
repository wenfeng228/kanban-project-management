package com.kanban.support;

import java.util.Map;

public final class DomainException extends RuntimeException {
    public enum Code {
        VALIDATION_ERROR,
        UNAUTHENTICATED,
        INVALID_CREDENTIALS,
        NOT_FOUND,
        SETUP_COMPLETE,
        CROSS_BOARD_MOVE,
        WIP_LIMIT,
        CONFLICT,
        SERVICE_UNAVAILABLE
    }

    private final Code code;
    private final Map<String, String> details;

    private DomainException(Code code, String message, Map<String, String> details) {
        super(message);
        this.code = code;
        this.details = Map.copyOf(details);
    }

    public Code code() {
        return code;
    }

    public Map<String, String> details() {
        return details;
    }

    public static DomainException validation(String field, String reason) {
        return new DomainException(Code.VALIDATION_ERROR, "Invalid request", Map.of(field, reason));
    }

    public static DomainException notFound() {
        return new DomainException(Code.NOT_FOUND, "Resource not found", Map.of());
    }

    public static DomainException capacity(int limit, int count) {
        return new DomainException(Code.WIP_LIMIT, "List capacity exceeded. Move work out or raise the limit.",
                Map.of("limit", Integer.toString(limit), "count", Integer.toString(count)));
    }

    public static DomainException conflict() {
        return new DomainException(Code.CONFLICT, "Resource changed; refresh and retry", Map.of());
    }

    public static DomainException crossBoardMove() {
        return new DomainException(Code.CROSS_BOARD_MOVE, "Cards cannot move between boards", Map.of());
    }

    public static DomainException setupComplete() {
        return new DomainException(Code.SETUP_COMPLETE, "Owner setup is complete", Map.of());
    }

    public static DomainException invalidCredentials() {
        return new DomainException(Code.INVALID_CREDENTIALS, "Invalid credentials", Map.of());
    }

    public static DomainException unauthenticated() {
        return new DomainException(Code.UNAUTHENTICATED, "Authentication required", Map.of());
    }

    public static DomainException serviceUnavailable() {
        return new DomainException(Code.SERVICE_UNAVAILABLE, "Service temporarily unavailable", Map.of());
    }
}

package com.kanban.api;

import com.fasterxml.jackson.core.JsonParseException;
import com.kanban.support.DomainException;
import java.sql.SQLException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger logger = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<ApiDtos.ApiError> domain(DomainException exception) {
        HttpStatus status = switch (exception.code()) {
            case VALIDATION_ERROR -> HttpStatus.BAD_REQUEST;
            case UNAUTHENTICATED, INVALID_CREDENTIALS -> HttpStatus.UNAUTHORIZED;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case SETUP_COMPLETE, CROSS_BOARD_MOVE, WIP_LIMIT, CONFLICT -> HttpStatus.CONFLICT;
            case SERVICE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return error(status, exception.code().name(), exception.getMessage(), exception.details());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiDtos.ApiError> invalidArgument(MethodArgumentNotValidException exception) {
        Map<String, String> details = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(field -> Map.of(field.getField(), "invalid"))
                .orElse(Map.of());
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Invalid request", details);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiDtos.ApiError> invalidPath() {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Invalid request", Map.of());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiDtos.ApiError> unreadable(HttpMessageNotReadableException exception) {
        boolean syntaxError = hasCause(exception, JsonParseException.class);
        return error(HttpStatus.BAD_REQUEST, syntaxError ? "MALFORMED_JSON" : "VALIDATION_ERROR",
                "Invalid request", Map.of());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiDtos.ApiError> unsupportedMediaType() {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
                "JSON content type required", Map.of());
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiDtos.ApiError> persistence(DataAccessException exception) {
        if (exception instanceof CannotAcquireLockException
                || exception instanceof PessimisticLockingFailureException
                || hasSqlState(exception, "40", 1205, 1213)) {
            return error(HttpStatus.CONFLICT, "CONFLICT", "Resource changed; refresh and retry", Map.of());
        }
        if (exception instanceof DataAccessResourceFailureException || hasSqlState(exception, "08")) {
            return error(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
                    "Service temporarily unavailable", Map.of());
        }
        if (exception instanceof DataIntegrityViolationException) {
            if (hasConstraintName(exception, "uk_users_singleton")
                    || hasConstraintName(exception, "uk_users_username")) {
                return error(HttpStatus.CONFLICT, "SETUP_COMPLETE", "Owner setup is complete", Map.of());
            }
            if (hasConstraintName(exception, "uk_boards_project") || hasConstraintName(exception, "fk_")) {
                return error(HttpStatus.CONFLICT, "CONFLICT", "Resource changed; refresh and retry", Map.of());
            }
        }
        logger.error("Unhandled persistence failure type={}", exception.getClass().getSimpleName());
        return internal();
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiDtos.ApiError> unexpected(Exception exception) {
        logger.error("Unhandled API failure type={}", exception.getClass().getSimpleName());
        return internal();
    }

    private ResponseEntity<ApiDtos.ApiError> internal() {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Unexpected server error", Map.of());
    }

    private ResponseEntity<ApiDtos.ApiError> error(HttpStatus status, String code,
                                                    String message, Map<String, String> details) {
        return ResponseEntity.status(status).body(new ApiDtos.ApiError(
                new ApiDtos.ErrorPayload(code, message, details)));
    }

    private boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasSqlState(Throwable throwable, String prefix, int... vendorCodes) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                if (sql.getSQLState() != null && sql.getSQLState().startsWith(prefix)) {
                    return true;
                }
                for (int code : vendorCodes) {
                    if (sql.getErrorCode() == code) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean hasConstraintName(Throwable throwable, String name) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (cause.getMessage() != null && cause.getMessage().contains(name)) {
                return true;
            }
        }
        return false;
    }
}

package com.kanban.api;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kanban.support.DomainException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

class ApiErrorContractTest {
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ErrorController())
                .setControllerAdvice(new ApiExceptionHandler()).build();
    }

    @Test
    void mapsTypedDomainErrorsToSafeEnvelope() throws Exception {
        mvc.perform(get("/api/test/validation"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.details.name").value("required"));
        mvc.perform(get("/api/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
        mvc.perform(get("/api/test/setup"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SETUP_COMPLETE"));
        mvc.perform(get("/api/test/cross-board"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CROSS_BOARD_MOVE"));
        mvc.perform(get("/api/test/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONFLICT"));
        mvc.perform(get("/api/test/credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"));
        mvc.perform(get("/api/test/unauthenticated"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
    }

    @Test
    void distinguishesMalformedJsonAndUnsupportedMediaType() throws Exception {
        mvc.perform(post("/api/test/json").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("MALFORMED_JSON"));
        mvc.perform(post("/api/test/json").contentType(MediaType.TEXT_PLAIN).content("value"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_MEDIA_TYPE"));
        mvc.perform(get("/api/test/id/invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
        mvc.perform(post("/api/test/validated").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void mapsUnavailableAndUnexpectedErrorsWithoutDetails() throws Exception {
        mvc.perform(get("/api/test/unavailable"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("SERVICE_UNAVAILABLE"));
        mvc.perform(get("/api/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.error.message").value("Unexpected server error"))
                .andExpect(jsonPath("$.error.details").isMap());
        mvc.perform(get("/api/test/singleton"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SETUP_COMPLETE"));
        mvc.perform(get("/api/test/unknown-constraint"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"));
    }

    @Test
    void responseDtosRejectIdsOutsideJavascriptSafeRange() {
        assertThrows(IllegalStateException.class, () -> new ApiDtos.Owner(
                9_007_199_254_740_992L, "owner", Instant.now()));
        assertThrows(IllegalStateException.class, () -> new ApiDtos.Project(
                0L, "project", Instant.now(), Instant.now()));
        assertThrows(IllegalStateException.class, () -> new ApiDtos.Board(
                1L, 9_007_199_254_740_992L, List.of()));
    }

    @RestController
    @RequestMapping("/api/test")
    static class ErrorController {
        @GetMapping("/{kind}")
        void fail(@PathVariable String kind) {
            switch (kind) {
                case "validation" -> throw DomainException.validation("name", "required");
                case "not-found" -> throw DomainException.notFound();
                case "setup" -> throw DomainException.setupComplete();
                case "cross-board" -> throw DomainException.crossBoardMove();
                case "conflict" -> throw DomainException.conflict();
                case "credentials" -> throw DomainException.invalidCredentials();
                case "unauthenticated" -> throw DomainException.unauthenticated();
                case "unavailable" -> throw new DataAccessResourceFailureException("database failure");
                case "singleton" -> throw new DataIntegrityViolationException("duplicate",
                        new SQLException("uk_users_singleton", "23000", 1062));
                case "unknown-constraint" -> throw new DataIntegrityViolationException("unknown");
                default -> throw new IllegalStateException("internal details must not leak");
            }
        }

        @GetMapping("/id/{id}")
        void id(@PathVariable Long id) {
        }

        record NameInput(@NotBlank String name) {
        }

        @PostMapping(value = "/validated", consumes = MediaType.APPLICATION_JSON_VALUE)
        NameInput validated(@Valid @RequestBody NameInput input) {
            return input;
        }

        @PostMapping(value = "/json", consumes = MediaType.APPLICATION_JSON_VALUE)
        Map<String, Object> json(@RequestBody Map<String, Object> body) {
            return body;
        }
    }
}

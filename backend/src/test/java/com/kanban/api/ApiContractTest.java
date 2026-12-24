package com.kanban.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class ApiContractTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4.7")
            .withDatabaseName("api_contract_test");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("spring.flyway.url", mysql::getJdbcUrl);
        registry.add("spring.flyway.user", mysql::getUsername);
        registry.add("spring.flyway.password", mysql::getPassword);
        registry.add("server.address", () -> "127.0.0.1");
        registry.add("server.port", () -> 0);
        registry.add("kanban.jwt-secret", () -> Base64.getEncoder().encodeToString(new byte[32]));
        registry.add("kanban.cors-origin", () -> "http://127.0.0.1:3000");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void allSeventeenRoutesPersistAuthoritativeStateAndEnforceAuth() throws Exception {
        assertEquals(401, status(get("/api/projects"), null));
        JsonNode owner = body(post("/api/auth/setup").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"owner\",\"password\":\"strong-password\"}"), null, 201);
        assertEquals("owner", owner.get("username").asText());
        assertFalse(owner.has("passwordHash"));
        assertEquals("SETUP_COMPLETE", body(post("/api/auth/setup")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"other\",\"password\":\"strong-password\"}"), null, 409)
                .at("/error/code").asText());
        assertEquals("INVALID_CREDENTIALS", body(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"owner\",\"password\":\"wrong-password\"}"), null, 401)
                .at("/error/code").asText());
        String token = body(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"owner\",\"password\":\"strong-password\"}"), null, 200)
                .get("token").asText();
        assertTrue(body(get("/api/projects"), token, 200).isArray());
        assertEquals("UNAUTHENTICATED", body(get("/api/projects")
                .header("Authorization", "Bearer " + token + "forged"), null, 401)
                .at("/error/code").asText());
        assertEquals("UNAUTHENTICATED", body(post("/api/projects")
                .contentType(MediaType.APPLICATION_JSON).content("{not json}"), null, 401)
                .at("/error/code").asText());
        assertEquals("MALFORMED_JSON", body(post("/api/projects")
                .contentType(MediaType.APPLICATION_JSON).content("{not json}"), token, 400)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(post("/api/projects")
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":null}"), token, 400)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(post("/api/projects")
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":123}"), token, 400)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(post("/api/projects")
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"ok\",\"ownerId\":1}"), token, 400)
                .at("/error/code").asText());
        assertEquals("UNSUPPORTED_MEDIA_TYPE", body(post("/api/projects")
                .contentType(MediaType.TEXT_PLAIN).content("name=oops"), token, 415)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(get("/api/projects/9007199254740992"), token, 400)
                .at("/error/code").asText());

        JsonNode project = body(post("/api/projects").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\" Project \"}"), token, 201);
        long projectId = project.get("id").asLong();
        assertEquals("Project", project.get("name").asText());
        assertEquals(projectId, body(get("/api/projects/{id}", projectId), token, 200).get("id").asLong());
        assertEquals("Renamed", body(patch("/api/projects/{id}", projectId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Renamed\"}"), token, 200)
                .get("name").asText());
        JsonNode board = body(get("/api/projects/{id}/board", projectId), token, 200);
        long boardId = board.get("id").asLong();
        assertEquals(3, board.get("lists").size());
        long firstList = board.at("/lists/0/id").asLong();
        long secondList = board.at("/lists/1/id").asLong();
        long thirdList = board.at("/lists/2/id").asLong();
        JsonNode extra = body(post("/api/boards/{id}/lists", boardId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Extra\"}"), token, 201);
        long extraList = extra.get("id").asLong();
        assertEquals(3, extra.get("position").asInt());
        assertEquals("Archive", body(patch("/api/lists/{id}", extraList)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Archive\"}"), token, 200)
                .get("name").asText());
        JsonNode ordered = body(put("/api/boards/{id}/lists/order", boardId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"listIds\":[" + extraList + "," + firstList + "," + secondList + "," + thirdList + "]}"),
                token, 200);
        assertEquals(extraList, ordered.at("/lists/0/id").asLong());
        assertEquals("VALIDATION_ERROR", body(put("/api/boards/{id}/lists/order", boardId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"listIds\":[" + firstList + "," + firstList + "]}"), token, 400)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(put("/api/boards/999999/lists/order")
                .contentType(MediaType.APPLICATION_JSON).content("{\"listIds\":[0]}"), token, 400)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(put("/api/boards/{id}/lists/order", boardId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"listIds\":[\"1\"]}"), token, 400)
                .at("/error/code").asText());

        JsonNode card = body(post("/api/lists/{id}/cards", firstList)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Task\",\"description\":\"Details\"}"), token, 201);
        long cardId = card.get("id").asLong();
        assertTrue(card.get("enteredAt").isTextual());
        String limitUrl = "/api/lists/{id}/limit";
        assertEquals(1, body(put(limitUrl, firstList).contentType(MediaType.APPLICATION_JSON)
                .content("{\"limit\":1}"), token, 200).get("wipLimit").asInt());
        assertEquals("WIP_LIMIT", body(post("/api/lists/{id}/cards", firstList)
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Overflow\"}"), token, 409)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(put(limitUrl, firstList).contentType(MediaType.APPLICATION_JSON)
                .content("{\"limit\":0}"), token, 400).at("/error/code").asText());
        assertTrue(body(delete(limitUrl, firstList), token, 200).get("wipLimit").isNull());
        assertEquals("Task", body(get("/api/cards/{id}", cardId), token, 200).get("title").asText());
        JsonNode patched = body(patch("/api/cards/{id}", cardId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"description\":null}"), token, 200);
        assertTrue(patched.get("description").isNull());
        assertEquals("Task", patched.get("title").asText());
        assertEquals("VALIDATION_ERROR", body(patch("/api/cards/{id}", cardId)
                .contentType(MediaType.APPLICATION_JSON).content("{}"), token, 400)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(patch("/api/cards/{id}", cardId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":null}"), token, 400)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(put("/api/cards/{id}/move", cardId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetListId\":" + secondList + ",\"targetPosition\":99}"), token, 400)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(put("/api/cards/{id}/move", cardId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetListId\":" + secondList + ",\"targetPosition\":0.5}"), token, 400)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(put("/api/cards/999999/move")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetListId\":0,\"targetPosition\":0}"), token, 400)
                .at("/error/code").asText());
        assertEquals("VALIDATION_ERROR", body(put("/api/cards/{id}/move", cardId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetListId\":\"" + secondList + "\",\"targetPosition\":0}"), token, 400)
                .at("/error/code").asText());
        JsonNode moved = body(put("/api/cards/{id}/move", cardId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetListId\":" + secondList + ",\"targetPosition\":0}"), token, 200);
        assertEquals(0, moved.at("/sourceList/cards").size());
        assertEquals(cardId, moved.at("/destinationList/cards/0/id").asLong());
        assertEquals(204, status(delete("/api/cards/{id}", cardId), token));
        assertEquals(404, status(get("/api/cards/{id}", cardId), token));
        assertEquals(204, status(delete("/api/lists/{id}", extraList), token));
        assertEquals(3, body(get("/api/projects/{id}/board", projectId), token, 200).get("lists").size());
        var deletion = mvc.perform(delete("/api/projects/{id}", projectId)
                .header("Authorization", "Bearer " + token)).andReturn();
        assertEquals(204, deletion.getResponse().getStatus(),
                deletion.getResolvedException() == null ? "" : deletion.getResolvedException().toString());
        assertEquals(0, body(get("/api/projects"), token, 200).size());
    }

    private int status(MockHttpServletRequestBuilder request, String token) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private JsonNode body(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        var response = mvc.perform(request).andReturn().getResponse();
        assertEquals(expected, response.getStatus(), response.getContentAsString());
        return json.readTree(response.getContentAsByteArray());
    }
}

package com.example.bitly;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:bitly-test;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class UrlApiTest {
    @Autowired MockMvc mvc;
    @Autowired UrlService service;
    @Autowired UrlRepository repository;

    @Test
    void createAndRedirect() throws Exception {
        String json = """
                {"longUrl":"https://example.com/articles/123","customAlias":"demo-link"}
                """;
        mvc.perform(post("/urls").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("demo-link"))
                .andExpect(jsonPath("$.shortUrl").value("http://127.0.0.1:8080/demo-link"));
        mvc.perform(get("/demo-link"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/articles/123"))
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post("/urls").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isConflict());
    }

    @Test
    void createGeneratedCodeAndRejectMissingOrInvalidLinks() throws Exception {
        mvc.perform(post("/urls").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"longUrl\":\"https://example.com/generated\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").isString());
        mvc.perform(get("/never-created")).andExpect(status().isNotFound());
        mvc.perform(post("/urls").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"longUrl\":\"javascript:alert(1)\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/urls").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void expiredMappingReturns410AndItsAliasCannotBeReused() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        assertTrue(repository.insert(new UrlMapping("expired-link", "https://example.com/old",
                now.minusSeconds(10), now.minusSeconds(1))));
        mvc.perform(get("/expired-link")).andExpect(status().isGone());
        mvc.perform(post("/urls").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"longUrl\":\"https://example.com/new\",\"customAlias\":\"expired-link\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void databaseAllowsOnlyOneConcurrentCustomAlias() throws Exception {
        Callable<Integer> create = () -> {
            try {
                service.create(new CreateUrlRequest("https://example.com/race", "race-alias", null));
                return 201;
            } catch (ResponseStatusException error) {
                return error.getStatusCode().value();
            }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var tasks = executor.invokeAll(List.of(create, create));
            List<Integer> codes = List.of(tasks.get(0).get(), tasks.get(1).get());
            assertTrue(codes.contains(201));
            assertTrue(codes.contains(409));
            assertEquals("https://example.com/race", repository.find("race-alias").orElseThrow().longUrl());
        }
    }
}

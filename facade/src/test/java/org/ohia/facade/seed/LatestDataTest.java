package org.ohia.facade.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** data=latest: every loader reads the newest commit, the pinned one stays the default, and nothing else can be named. */
@SpringBootTest
@AutoConfigureMockMvc
class LatestDataTest {

    static final String AUTH = "Bearer unit-test-token-123";
    static final String PIN = "pinnedref";
    static final String NEWEST = "0123456789abcdef0123456789abcdef01234567";
    /** Every data file asked for, and the answer to "which commit is newest". */
    static final List<String> asked = new CopyOnWriteArrayList<>();
    static volatile String newestAnswer;
    static final HttpServer HOST;

    static {
        try {
            HOST = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            HOST.createContext("/", ex -> {
                String path = ex.getRequestURI().getPath();
                byte[] body;
                if (path.equals("/newest")) {
                    body = newestAnswer.getBytes(StandardCharsets.UTF_8);
                } else {
                    asked.add(path);
                    // only the oral EOB files exist here; every other loader stops at its first file
                    try (var in = LatestDataTest.class.getResourceAsStream("/oral-eob/" + path.substring(path.lastIndexOf('/') + 1))) {
                        body = in == null ? null : in.readAllBytes();
                    }
                }
                ex.sendResponseHeaders(body == null ? 404 : 200, body == null ? -1 : body.length);
                if (body != null) {
                    ex.getResponseBody().write(body);
                }
                ex.close();
            });
            HOST.start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws IOException {
        Path dir = Files.createTempDirectory("latest-data");
        String host = "http://127.0.0.1:" + HOST.getAddress().getPort();
        r.add("facade.api-token", () -> "unit-test-token-123");
        r.add("facade.data-dir", dir::toString);
        r.add("facade.seed.latest-url", () -> host + "/newest");
        r.add("facade.use-cases.uc04a.data-ref", () -> PIN);
        for (String set : List.of("seed", "eob", "patient-access", "patient-data", "story", "interactions", "provider-access")) {
            r.add("facade." + set + ".data-base-url", () -> host);
            r.add("facade." + set + ".data-ref", () -> PIN);
        }
    }

    @Autowired
    MockMvc mvc;

    @BeforeEach
    void reset() {
        asked.clear();
        newestAnswer = "{\"ref\":\"refs/heads/main\",\"object\":{\"type\":\"commit\",\"sha\":\"" + NEWEST + "\"}}";
    }

    private void load(String uri) throws Exception {
        mvc.perform(post(uri).header(HttpHeaders.AUTHORIZATION, AUTH));
    }

    @ParameterizedTest
    @ValueSource(strings = {"seed?useCase=uc07&", "seed?useCase=uc04a&", "seed-eob?", "seed-patient-data?", "seed-patient-access?",
            "seed-provider-access?", "seed-story/uc03?", "seed-interactions/uc05?", "seed-interactions/uc08?"})
    void everyLoaderReadsTheVersionAskedFor(String call) throws Exception {
        load("/ode/admin/" + call + "data=latest");
        assertFalse(asked.isEmpty());
        assertTrue(asked.stream().allMatch(p -> p.startsWith("/" + NEWEST + "/")), asked.toString());
        asked.clear();
        load("/ode/admin/" + call);
        assertFalse(asked.isEmpty());
        assertTrue(asked.stream().allMatch(p -> p.startsWith("/" + PIN + "/")), asked.toString());
    }

    @Test
    void reportsTheCommitItLoadedAndGoesBackToThePinnedOne() throws Exception {
        mvc.perform(post("/ode/admin/seed-eob?data=latest").header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ref").value(NEWEST)).andExpect(jsonPath("$.resources").value(5));
        mvc.perform(post("/ode/admin/seed-eob").header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ref").value(PIN));
    }

    @Test
    void refusesAnyOtherVersionWithoutFetching() throws Exception {
        for (String other : List.of(NEWEST, "main", "../evil")) {
            mvc.perform(post("/ode/admin/seed-eob").param("data", other).header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().is(422));
        }
        assertEquals(List.of(), asked);
    }

    @Test
    void anUnusableAnswerAboutTheNewestCommitLoadsNothing() throws Exception {
        for (String bad : List.of("{}", "not json", "{\"object\":{\"sha\":\"main\"}}")) {
            newestAnswer = bad;
            mvc.perform(post("/ode/admin/seed-eob?data=latest").header(HttpHeaders.AUTHORIZATION, AUTH)).andExpect(status().is(502));
        }
        assertEquals(List.of(), asked);
    }
}

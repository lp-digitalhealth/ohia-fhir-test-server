package org.ohia.facade.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ohia.facade.UcStubs;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** UC05 and UC08: every interaction reaches HAPI in story order, only Subscriptions are changed, and a bad set sends nothing. */
@SpringBootTest
@AutoConfigureMockMvc
class InteractionsSeedTest {

    static final String AUTH = "Bearer unit-test-token-123";
    static final Map<String, String> files = new ConcurrentHashMap<>();
    static final List<JsonNode> sent = new CopyOnWriteArrayList<>();
    static volatile int hapiStatus;
    static final HttpServer HOST;

    static {
        try {
            HOST = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            HOST.createContext("/ref/", ex -> {
                String text = files.get(ex.getRequestURI().getPath().substring("/ref/".length()));
                byte[] body = text == null ? null : text.getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(body == null ? 404 : 200, body == null ? -1 : body.length);
                if (body != null) {
                    ex.getResponseBody().write(body);
                }
                ex.close();
            });
            HOST.createContext("/fhir", ex -> {
                sent.add(UcStubs.M.readTree(ex.getRequestBody().readAllBytes()));
                ex.sendResponseHeaders(hapiStatus, -1);
                ex.close();
            });
            HOST.start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws IOException {
        String host = "http://127.0.0.1:" + HOST.getAddress().getPort();
        String dir = Files.createTempDirectory("interactions").toString();
        r.add("facade.api-token", () -> "unit-test-token-123");
        r.add("facade.data-dir", () -> dir);
        r.add("facade.hapi-base-url", () -> host + "/fhir");
        r.add("facade.interactions.data-base-url", () -> host);
        r.add("facade.interactions.data-ref", () -> "ref");
        r.add("facade.interactions.uc05[0]", () -> "one.json");
        r.add("facade.interactions.uc05[1]", () -> "two.json");
        r.add("facade.interactions.uc08[0]", () -> "kidney.json");
    }

    @Autowired
    MockMvc mvc;

    private static String bundle(String... resources) {
        return Stream.of(resources).map(r -> {
            String[] p = r.split("[/ ]");
            return "{\"resource\":{\"resourceType\":\"" + p[0] + "\",\"id\":\"" + p[1] + "\",\"status\":\"" + p[2]
                    + "\"},\"request\":{\"method\":\"PUT\",\"url\":\"" + p[0] + "/" + p[1] + "\"}}";
        }).collect(Collectors.joining(",", "{\"resourceType\":\"Bundle\",\"type\":\"transaction\",\"entry\":[", "]}"));
    }

    @BeforeEach
    void reset() {
        sent.clear();
        hapiStatus = 200;
        files.put("one.json", bundle("Task/t requested", "Subscription/s active"));
        files.put("two.json", bundle("Task/t completed", "Subscription/s active", "Observation/o final"));
    }

    private void load(int expected) throws Exception {
        mvc.perform(post("/ode/admin/seed-interactions/uc05").header("Authorization", AUTH)).andExpect(status().is(expected));
    }

    @Test
    void sendsEveryInteractionInOrderAndSwitchesOnlyTheSubscriptionsOff() throws Exception {
        mvc.perform(post("/ode/admin/seed-interactions/uc05").header("Authorization", AUTH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ref").value("ref")).andExpect(jsonPath("$.entries[0]").value(2)).andExpect(jsonPath("$.entries[1]").value(3))
                .andExpect(jsonPath("$.resources").value(3)).andExpect(jsonPath("$.subscriptionsOff[0]").value("Subscription/s"));
        assertEquals(List.of(UcStubs.M.readTree(bundle("Task/t requested", "Subscription/s off")),
                UcStubs.M.readTree(bundle("Task/t completed", "Subscription/s off", "Observation/o final"))), sent);
    }

    @Test
    void eachUseCaseLoadsItsOwnFilesAndAnUnknownOneNothing() throws Exception {
        files.put("kidney.json", bundle("Patient/k active"));
        mvc.perform(post("/ode/admin/seed-interactions/uc08").header("Authorization", AUTH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.useCase").value("uc08")).andExpect(jsonPath("$.resources").value(1));
        assertEquals(List.of(UcStubs.M.readTree(bundle("Patient/k active"))), sent);
        mvc.perform(post("/ode/admin/seed-interactions/uc99").header("Authorization", AUTH)).andExpect(status().isNotFound());
        assertEquals(1, sent.size());
    }

    @Test
    void needsTheToken() throws Exception {
        mvc.perform(post("/ode/admin/seed-interactions/uc05")).andExpect(status().isUnauthorized());
        assertEquals(List.of(), sent);
    }

    /** The bad file is always the last one: nothing of the good file before it may reach HAPI. */
    @Test
    void aBadSetSendsNothing() throws Exception {
        String good = files.get("two.json");
        for (String bad : List.of("not json", "{\"resourceType\":\"Patient\",\"id\":\"p\"}", bundle(), good.replace("transaction", "collection"),
                good.replace("PUT", "POST"), good.replace("\"url\":\"Task/t\"", "\"url\":\"Task/x\""),
                bundle("Task/t completed", "Task/t completed", "Subscription/s active"), bundle("Task/t completed"))) {
            files.put("two.json", bad);
            load(422);
        }
        files.remove("two.json");
        load(502);
        assertEquals(List.of(), sent);
    }

    @Test
    void saysSoWhenHapiRefuses() throws Exception {
        hapiStatus = 400;
        load(502);
        assertEquals(1, sent.size());
    }
}

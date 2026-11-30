package org.ohia.facade.story;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Loading and reading the replayed UC03 story: the steps are stored as fetched, a bad set changes nothing, and
 * everything needs the token. The data host here serves small made-up Bundles; the real files are not copied in.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StoryTest {

    static final String TOKEN = "unit-test-token-123";
    static final String AUTH = "Bearer " + TOKEN;
    static final Path dataDir = tempDir();
    /** What the stand-in data host serves, by file name. A missing name is a 404. */
    static final Map<String, byte[]> files = new ConcurrentHashMap<>();
    static final HttpServer HOST;

    static {
        try {
            HOST = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            HOST.createContext("/", ex -> {
                String path = ex.getRequestURI().getPath();
                byte[] body = path.startsWith("/storyref/") ? files.get(path.substring("/storyref/".length())) : null;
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
    static void props(DynamicPropertyRegistry r) {
        r.add("facade.api-token", () -> TOKEN);
        r.add("facade.data-dir", dataDir::toString);
        r.add("facade.story.data-base-url", () -> "http://127.0.0.1:" + HOST.getAddress().getPort());
        r.add("facade.story.data-ref", () -> "storyref");
        r.add("facade.story.uc03-steps[0]", () -> "one.json");
        r.add("facade.story.uc03-steps[1]", () -> "two.json");
        r.add("facade.story.uc03-steps[2]", () -> "three.json");
    }

    @Autowired
    MockMvc mvc;

    static byte[] bundle(int extra) {
        StringBuilder b = new StringBuilder("{\"resourceType\":\"Bundle\",\"type\":\"transaction\",\"entry\":[\n  {\"resource\":{\"resourceType\":\"Patient\",\"id\":\"p\"}}");
        for (int i = 0; i < extra; i++) {
            b.append(",{\"resource\":{\"resourceType\":\"Task\",\"id\":\"t").append(i).append("\"}}");
        }
        return b.append("]}").toString().getBytes(StandardCharsets.UTF_8);
    }

    @BeforeEach
    void reset() throws IOException {
        Path story = dataDir.resolve("story");
        if (Files.exists(story)) {
            try (Stream<Path> s = Files.walk(story)) {
                s.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            }
        }
        files.clear();
        files.put("one.json", bundle(1));
        files.put("two.json", bundle(2));
        files.put("three.json", bundle(5));
    }

    private void load(int expected) throws Exception {
        mvc.perform(post("/ode/admin/seed-story/uc03").header("Authorization", AUTH)).andExpect(status().is(expected));
    }

    @Test
    void beforeLoadingItSaysNothingIsLoadedAndAStepIsNotFound() throws Exception {
        mvc.perform(get("/ode/story/uc03").header("Authorization", AUTH)).andExpect(status().isOk()).andExpect(jsonPath("$.loaded").value(false));
        mvc.perform(get("/ode/story/uc03/steps/1").header("Authorization", AUTH)).andExpect(status().isNotFound());
    }

    @Test
    void aLoadStoresEveryStepAsFetchedAndSaysWhichDataItCameFrom() throws Exception {
        mvc.perform(post("/ode/admin/seed-story/uc03").header("Authorization", AUTH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ref").value("storyref")).andExpect(jsonPath("$.entries.length()").value(3));
        mvc.perform(get("/ode/story/uc03").header("Authorization", AUTH)).andExpect(jsonPath("$.loaded").value(true))
                .andExpect(jsonPath("$.ref").value("storyref")).andExpect(jsonPath("$.entries[0]").value(2)).andExpect(jsonPath("$.entries[2]").value(6));
        for (int n = 1; n <= 3; n++) {
            byte[] back = mvc.perform(get("/ode/story/uc03/steps/" + n).header("Authorization", AUTH)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray();
            assertArrayEquals(files.get(new String[] {"one.json", "two.json", "three.json"}[n - 1]), back, "step " + n);
        }
        mvc.perform(get("/ode/story/uc03/steps/4").header("Authorization", AUTH)).andExpect(status().isNotFound());
        mvc.perform(get("/ode/story/uc03/steps/0").header("Authorization", AUTH)).andExpect(status().isNotFound());
    }

    @Test
    void everythingNeedsTheToken() throws Exception {
        load(200);
        mvc.perform(post("/ode/admin/seed-story/uc03")).andExpect(status().isUnauthorized());
        mvc.perform(get("/ode/story/uc03")).andExpect(status().isUnauthorized());
        mvc.perform(get("/ode/story/uc03/steps/1")).andExpect(status().isUnauthorized());
    }

    /** Controls: each kind of bad set is refused, and the set loaded before it is still the one served. */
    @Test
    void aBadSetIsRefusedAndLeavesTheEarlierSetInPlace() throws Exception {
        load(200);
        byte[] good = files.get("two.json");

        files.put("two.json", "{\"resourceType\":\"Patient\",\"id\":\"p\"}".getBytes(StandardCharsets.UTF_8));
        load(422); // not a Bundle
        files.put("two.json", "{\"resourceType\":\"Bundle\",\"entry\":[{\"resource\":{\"resourceType\":\"Task\",\"id\":\"t\"}}]}".getBytes(StandardCharsets.UTF_8));
        load(422); // no Patient
        files.put("two.json", "not json".getBytes(StandardCharsets.UTF_8));
        load(422);
        files.put("two.json", good);
        files.put("three.json", bundle(0));
        load(422); // a later step smaller than the one before it: not cumulative, or out of order
        files.remove("three.json");
        load(502); // the data host has no such file

        byte[] served = mvc.perform(get("/ode/story/uc03/steps/2").header("Authorization", AUTH)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(good, served);
        mvc.perform(get("/ode/story/uc03").header("Authorization", AUTH)).andExpect(jsonPath("$.entries[2]").value(6));
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("facade-test-story");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

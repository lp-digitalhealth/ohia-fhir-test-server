package org.ohia.facade.receive;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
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

/**
 * The organizer's "load the sample" action: this server's own UC07 referral appears on the receiving side with its
 * radiographs, and the receipt says plainly that no sender was called. Stand-ins: data host and HAPI (UcStubs).
 */
@SpringBootTest
@AutoConfigureMockMvc
class SampleLoaderTest {

    static final String TOKEN = "unit-test-token-123";
    static final String AUTH = "Bearer " + TOKEN;
    static final Path dataDir = tempDir();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("facade.api-token", () -> TOKEN);
        r.add("facade.data-dir", dataDir::toString);
        r.add("facade.public-base-url", () -> "https://facade.test");
        r.add("facade.hapi-base-url", UcStubs::hapiBaseUrl);
        r.add("facade.seed.data-base-url", UcStubs::dataBaseUrl);
        r.add("facade.seed.data-ref", () -> UcStubs.REF);
        r.add("facade.seed.package-path", () -> UcStubs.PKG);
    }

    @Autowired
    MockMvc mvc;

    @BeforeEach
    void clean() throws IOException {
        UcStubs.reset();
        if (Files.exists(dataDir)) {
            try (Stream<Path> s = Files.walk(dataDir)) {
                s.sorted(Comparator.reverseOrder()).filter(p -> !p.equals(dataDir)).forEach(f -> f.toFile().delete());
            }
        }
    }

    private JsonNode load() throws Exception {
        return UcStubs.M.readTree(mvc.perform(post("/ode/admin/load-sample?useCase=uc07").header("Authorization", AUTH)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    @Test
    void oneCallSeedsTheDataAndPutsTheReferralAndItsRadiographsOnTheReceivingSide() throws Exception {
        JsonNode receipt = load();
        assertEquals("uc07", receipt.get("useCase").asText());
        assertEquals("complete", receipt.get("state").asText());
        assertEquals("REF-2026-UC07-001", receipt.get("referralId").asText());
        assertEquals(2, receipt.get("objects").size());
        for (JsonNode o : receipt.get("objects")) {
            assertEquals("saved", o.get("status").asText());
            assertTrue(o.get("viewable").asBoolean());
            assertEquals(o.get("declaredSha256").asText(), o.get("sha256").asText());
            byte[] served = mvc.perform(get("/ode/receipts/" + receipt.get("id").asText() + "/images/" + o.get("fileKey").asText()).header("Authorization", AUTH))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            assertArrayEquals(UcStubs.fixtureBytes("radiograph-" + o.get("entryId").asText().substring("arex-entry-".length()) + ".png"), served);
        }
        // it is listed like any received referral, with its payload and the notice to the plan
        mvc.perform(get("/ode/receipts?useCase=uc07").header("Authorization", AUTH)).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/ode/receipts/" + receipt.get("id").asText() + "/payload").header("Authorization", AUTH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("transaction"));
        mvc.perform(get("/ode/payer/notifications?referralId=REF-2026-UC07-001").header("Authorization", AUTH)).andExpect(jsonPath("$.length()").value(1));
    }

    /** The receipt must not read as if a partner sent it or as if an ARex pull succeeded. */
    @Test
    void theReceiptSaysItIsALocalSampleAndClaimsNoCallback() throws Exception {
        JsonNode receipt = load();
        boolean said = false;
        for (JsonNode f : receipt.get("findings")) {
            said |= "SAMPLE_LOADED_LOCALLY".equals(f.get("code").asText()) && f.get("message").asText().contains("No sender was called");
        }
        assertTrue(said, receipt.get("findings").toString());
        assertTrue(receipt.get("sender").isNull() && receipt.get("tokenEndpoint").isNull());
        assertEquals(1, receipt.get("steps").size());
        assertEquals("sample", receipt.get("steps").get(0).get("name").asText());
    }

    @Test
    void itCanBeLoadedAgainAndNeedsTheTokenAndAKnownUseCase() throws Exception {
        load();
        load();
        mvc.perform(get("/ode/receipts?useCase=uc07").header("Authorization", AUTH)).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(post("/ode/admin/load-sample?useCase=uc07")).andExpect(status().isUnauthorized());
        mvc.perform(post("/ode/admin/load-sample?useCase=uc99").header("Authorization", AUTH)).andExpect(status().isUnprocessableEntity());
    }

    /** Control: if the data repository's image does not match its published digest, nothing is loaded. */
    @Test
    void aTamperedImageInTheDataStopsTheLoad() throws Exception {
        UcStubs.tamper = true;
        mvc.perform(post("/ode/admin/load-sample?useCase=uc07").header("Authorization", AUTH)).andExpect(status().is4xxClientError());
        mvc.perform(get("/ode/receipts").header("Authorization", AUTH)).andExpect(jsonPath("$.length()").value(0));
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("facade-test-sample");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

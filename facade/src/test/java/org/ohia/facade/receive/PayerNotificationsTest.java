package org.ohia.facade.receive;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ohia.facade.Uc04aFixture;
import org.ohia.facade.UcStubs;
import org.ohia.facade.arexclient.ArexSenderStub;
import org.ohia.facade.keys.ServerKeyStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * UC07 interaction 1 for the payer and for the page: the provider-to-payer notification that arrives inside the
 * referral Bundle (F17) is listed and found again by referral id, and the payload is kept exactly as received.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PayerNotificationsTest {

    static final String S1 = "unit-test-token-123";
    static final String AUTH = "Bearer " + S1;
    static final Path dataDir = tempDir();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("facade.api-token", () -> S1);
        r.add("facade.data-dir", dataDir::toString);
        r.add("facade.hapi-base-url", UcStubs::hapiBaseUrl);
        r.add("facade.public-base-url", () -> "https://facade.test");
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ServerKeyStore keys;
    @Autowired
    ReceiptStore store;

    ArexSenderStub sender;
    ObjectNode uc07;

    @BeforeEach
    void setUp() throws IOException {
        UcStubs.reset();
        Path received = dataDir.resolve("received");
        if (Files.exists(received)) {
            try (Stream<Path> s = Files.walk(received)) {
                s.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            }
        }
        uc07 = (ObjectNode) UcStubs.M.readTree(UcStubs.fixtureText("interaction-01-bundle.json"));
        Map<String, byte[]> images = new LinkedHashMap<>();
        for (ObjectNode e : Uc04aFixture.contentEntries(uc07)) {
            String id = e.get("id").asText();
            images.put(id, UcStubs.fixtureBytes("radiograph-" + id.substring("arex-entry-".length()) + ".png"));
        }
        sender = new ArexSenderStub(keys.publicJwks(), "ohia-test-server", Uc04aFixture.manifest(uc07), images);
        Uc04aFixture.refs(uc07, sender.base());
    }

    @AfterEach
    void tearDown() {
        sender.stop();
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("facade-test-payer");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private JsonNode receive(String useCase, String body) throws Exception {
        return UcStubs.M.readTree(mvc.perform(post("/ode/receive/" + useCase + "?wait=true").header("Authorization", AUTH)
                .contentType("application/fhir+json").content(body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void theNotificationInAUc07ReferralIsListedForThePayer() throws Exception {
        JsonNode receipt = receive("uc07", uc07.toString());
        mvc.perform(get("/ode/payer/notifications").header("Authorization", AUTH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].receiptId").value(receipt.get("id").asText()))
                .andExpect(jsonPath("$[0].useCase").value("uc07"))
                .andExpect(jsonPath("$[0].referralId").value("REF-2026-UC07-001"))
                .andExpect(jsonPath("$[0].notification.communicationId").value("communication-payer-notification"))
                .andExpect(jsonPath("$[0].notification.referral").value("ServiceRequest/servicerequest-referral"))
                .andExpect(jsonPath("$[0].notification.recipient").value("DentaQuest USA Insurance Company, Inc."))
                .andExpect(jsonPath("$[0].notification.sender").value("Dr. Mary Parker, DDS"))
                .andExpect(jsonPath("$[0].notification.patient").value("Joe Castle"))
                .andExpect(jsonPath("$[0].notification.sent").value("2026-07-08T10:16:00-05:00"));
    }

    @Test
    void itIsFoundAgainByReferralIdAndNotUnderAnotherOne() throws Exception {
        receive("uc07", uc07.toString());
        mvc.perform(get("/ode/payer/notifications?referralId=REF-2026-UC07-001").header("Authorization", AUTH))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/ode/payer/notifications?referralId=REF-2026-UC07-999").header("Authorization", AUTH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    /** Control: a referral that carries no notice to a payer adds nothing to the feed. */
    @Test
    void aReferralWithoutANotificationAddsNothing() throws Exception {
        for (JsonNode e : uc07.get("entry")) {
            if ("Communication".equals(e.path("resource").path("resourceType").asText())) {
                ((ObjectNode) e.get("resource")).remove("recipient");
            }
        }
        receive("uc07", uc07.toString());
        mvc.perform(get("/ode/payer/notifications").header("Authorization", AUTH)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void thePayloadIsKeptExactlyAsReceived() throws Exception {
        String sent = uc07.toPrettyString();
        JsonNode receipt = receive("uc07", sent);
        byte[] back = mvc.perform(get("/ode/receipts/" + receipt.get("id").asText() + "/payload").header("Authorization", AUTH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(sent.getBytes(StandardCharsets.UTF_8), back);
    }

    @Test
    void bothNeedTheTokenAndAnUnknownReceiptIsNotFound() throws Exception {
        JsonNode receipt = receive("uc07", uc07.toString());
        mvc.perform(get("/ode/payer/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(get("/ode/receipts/" + receipt.get("id").asText() + "/payload")).andExpect(status().isUnauthorized());
        mvc.perform(get("/ode/receipts/00000000-0000-0000-0000-000000000000/payload").header("Authorization", AUTH)).andExpect(status().isNotFound());
        mvc.perform(get("/ode/receipts/..%2F..%2Fkeys/payload").header("Authorization", AUTH)).andExpect(status().is4xxClientError());
    }

    /** A receipt written before payloads were kept has neither file: it is skipped, and its payload is a plain 404. */
    @Test
    void anOlderReceiptWithoutTheNewFilesStillWorks() throws Exception {
        JsonNode receipt = receive("uc07", uc07.toString());
        Path dir = dataDir.resolve("received").resolve(receipt.get("id").asText());
        Files.delete(dir.resolve("payload.json"));
        Files.delete(dir.resolve("notifications.json"));
        mvc.perform(get("/ode/payer/notifications").header("Authorization", AUTH)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/ode/receipts/" + receipt.get("id").asText() + "/payload").header("Authorization", AUTH)).andExpect(status().isNotFound());
        mvc.perform(get("/ode/receipts/" + receipt.get("id").asText()).header("Authorization", AUTH)).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ the rule itself, without a server

    private static List<JsonNode> resources(String communication) throws IOException {
        List<JsonNode> list = new ArrayList<>();
        list.add(UcStubs.M.readTree("{\"resourceType\":\"Organization\",\"id\":\"payer-1\",\"name\":\"Example Dental Plan\"}"));
        list.add(UcStubs.M.readTree("{\"resourceType\":\"Patient\",\"id\":\"p1\",\"name\":[{\"given\":[\"Ann\"],\"family\":\"Lee\"}]}"));
        list.add(UcStubs.M.readTree(communication));
        return list;
    }

    @Test
    void absoluteReferencesAndMissingDisplayTextAreResolvedFromThePayload() throws Exception {
        List<PayerNotifications.Notification> found = PayerNotifications.find(resources("{\"resourceType\":\"Communication\",\"id\":\"c1\","
                + "\"basedOn\":[{\"reference\":\"https://sender.example.org/fhir/ServiceRequest/sr-9\"}],"
                + "\"subject\":{\"reference\":\"Patient/p1\"},"
                + "\"recipient\":[{\"reference\":\"https://sender.example.org/fhir/Organization/payer-1\"}],"
                + "\"payload\":[{\"contentString\":\"Referred.\"},{\"contentString\":\"Tooth 4.\"}]}"));
        assertEquals(1, found.size());
        assertEquals("ServiceRequest/sr-9", found.get(0).referral());
        assertEquals("Example Dental Plan", found.get(0).recipient());
        assertEquals("Ann Lee", found.get(0).patient());
        assertEquals("Referred. Tooth 4.", found.get(0).text());
    }

    /** Control: a note to a clinician, or one not about a referral, is not a notification to a payer. */
    @Test
    void aNoteToAClinicianOrOneNotAboutAReferralIsNotOne() throws Exception {
        assertTrue(PayerNotifications.find(resources("{\"resourceType\":\"Communication\",\"id\":\"c2\","
                + "\"basedOn\":[{\"reference\":\"ServiceRequest/sr-9\"}],\"recipient\":[{\"reference\":\"PractitionerRole/pr-1\"}]}")).isEmpty());
        assertTrue(PayerNotifications.find(resources("{\"resourceType\":\"Communication\",\"id\":\"c3\","
                + "\"recipient\":[{\"reference\":\"Organization/payer-1\"}]}")).isEmpty());
    }
}

package org.ohia.facade.send;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ohia.facade.UcStubs;
import org.ohia.facade.arex.AccessTokenStore;
import org.ohia.facade.suite.PullLog;
import org.ohia.facade.suite.SuiteCsv;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The developer's test suites: a received referral and a sent referral judged test by test, and the CSV export.
 * Stand-ins: data host and HAPI (UcStubs), and a receiver that accepts or refuses what it is sent (ReceiverStub).
 */
@SpringBootTest
@AutoConfigureMockMvc
class SuiteTest {

    static final String TOKEN = "unit-test-token-123";
    static final String AUTH = "Bearer " + TOKEN;
    static final Path dataDir = tempDir("facade-test-suite");
    static final Path clientsFile = dataDir.resolveSibling(dataDir.getFileName() + "-clients.json");
    static final ReceiverStub receiver = new ReceiverStub();

    static {
        try {
            Files.writeString(clientsFile, "{\"clients\":["
                    + "{\"clientId\":\"tester-a\",\"requestingOrganization\":\"Organization/org-restorative-dental-tx\","
                    + "\"allowedTargetPrefixes\":[\"" + receiver.baseUrl() + "\"],\"jwks\":{\"keys\":[]}},"
                    + "{\"clientId\":\"tester-gainwell\",\"requestingOrganization\":\"Organization/org-restorative-dental-tx\","
                    + "\"organizationsByUseCase\":{\"uc03\":\"Organization/org-gainwell\"},"
                    + "\"allowedTargetPrefixes\":[\"" + receiver.baseUrl() + "\"],\"jwks\":{\"keys\":[]}},"
                    + "{\"clientId\":\"tester-down\",\"requestingOrganization\":\"Organization/org-restorative-dental-tx\","
                    + "\"allowedTargetPrefixes\":[\"http://127.0.0.1:1/fhir\"],\"jwks\":{\"keys\":[]}}]}", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static final String[][] OUTCOME_FILES = {{"arex-entry-postop-periapical", "radiograph-postop.png"}, {"arex-entry-bitewing", "radiograph-bitewing.png"},
            {"arex-entry-periapical", "radiograph-periapical.png"}, {"arex-entry-pa-periapical", "radiograph-pa-periapical.png"},
            {"arex-entry-pa-bitewing", "radiograph-pa-bitewing.png"}, {"arex-entry-pa-narrative", "clinical-note-pa-narrative.txt"}};
    /** Serves src/test/resources/outcome (copied from ohia-test-data commit 37cfc21) the way the data host would. */
    static final com.sun.net.httpserver.HttpServer OUTCOME_HOST;

    static {
        try {
            OUTCOME_HOST = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            OUTCOME_HOST.createContext("/outref/", ex -> {
                String name = ex.getRequestURI().getPath().substring("/outref/".length());
                try (var in = SuiteTest.class.getResourceAsStream(name.contains("/") ? "/" + name : "/outcome/" + name)) {
                    byte[] body = in == null ? new byte[0] : in.readAllBytes();
                    ex.sendResponseHeaders(in == null ? 404 : 200, body.length == 0 ? -1 : body.length);
                    if (body.length > 0) {
                        ex.getResponseBody().write(body);
                    }
                }
                ex.close();
            });
            OUTCOME_HOST.start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("facade.api-token", () -> TOKEN);
        r.add("facade.data-dir", dataDir::toString);
        r.add("facade.clients-file", clientsFile::toString);
        r.add("facade.public-base-url", () -> "https://facade.test");
        r.add("facade.hapi-base-url", UcStubs::hapiBaseUrl);
        r.add("facade.seed.data-base-url", UcStubs::dataBaseUrl);
        r.add("facade.seed.data-ref", () -> UcStubs.REF);
        r.add("facade.seed.package-path", () -> UcStubs.PKG);
        r.add("facade.outcome.data-base-url", () -> "http://127.0.0.1:" + OUTCOME_HOST.getAddress().getPort());
        r.add("facade.outcome.data-ref", () -> "outref");
        r.add("facade.outcome.bundle", () -> "interaction-04-bundle.json");
        r.add("facade.outcome.uc04a.bundle", () -> "outcome-uc04a/interaction-04-bundle.json");
        r.add("facade.outcome.uc04a.payloads.arex-entry-posttreatment-periapical", () -> "outcome-uc04a/radiograph-posttreatment.png");
        r.add("facade.outcome.uc04a.payloads.arex-entry-photo-1", () -> "uc04a-i1/intraoral-photo-1.jpg");
        r.add("facade.outcome.uc04a.payloads.arex-entry-photo-2", () -> "uc04a-i1/intraoral-photo-2.jpg");
        for (String[] f : OUTCOME_FILES) {
            r.add("facade.outcome.payloads." + f[0], () -> f[1]);
        }
        r.add("facade.practice-record.data-base-url", () -> "http://127.0.0.1:" + OUTCOME_HOST.getAddress().getPort());
        r.add("facade.practice-record.data-ref", () -> "outref");
        r.add("facade.practice-record.bundle", () -> "interaction-05-bundle.json");
        r.add("facade.story.data-base-url", () -> "http://127.0.0.1:" + OUTCOME_HOST.getAddress().getPort());
        r.add("facade.story.data-ref", () -> "outref");
        r.add("facade.hie.sample-bundle", () -> "uc03-interaction-01-bundle.json");
        r.add("facade.story.uc03-steps[0]", () -> "uc03-interaction-01-bundle.json");
        r.add("facade.story.uc03-steps[1]", () -> "uc03-interaction-02-bundle.json");
        r.add("facade.story.uc03-steps[2]", () -> "unused.json");
        r.add("facade.story.uc03-steps[3]", () -> "uc03-interaction-04-bundle.json");
        r.add("facade.send.allow-http", () -> "true");
        r.add("facade.send.allow-private-targets", () -> "true");
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ManifestStore manifests;
    @Autowired
    AccessTokenStore tokens;
    @Autowired
    PullLog pulls;
    @Autowired
    com.fasterxml.jackson.databind.ObjectMapper springMapper;

    @BeforeEach
    void reset() throws IOException {
        UcStubs.reset();
        receiver.reset();
        if (Files.exists(dataDir)) {
            try (Stream<Path> s = Files.walk(dataDir)) {
                s.sorted(Comparator.reverseOrder()).filter(p -> !p.equals(dataDir)).forEach(f -> f.toFile().delete());
            }
        }
    }

    private JsonNode json(String path) throws Exception {
        return UcStubs.M.readTree(mvc.perform(get(path).header("Authorization", AUTH)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }

    private JsonNode send(String clientId, String target) throws Exception {
        mvc.perform(post("/ode/admin/seed").header("Authorization", AUTH)).andExpect(status().isOk());
        return UcStubs.M.readTree(mvc.perform(post("/ode/send").header("Authorization", AUTH).contentType("application/json")
                .content("{\"clientId\":\"" + clientId + "\",\"targetBaseUrl\":\"" + target + "\"}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static String result(JsonNode run, String testId) {
        for (JsonNode g : run.get("groups")) {
            for (JsonNode t : g.get("tests")) {
                if (testId.equals(t.get("id").asText())) {
                    return t.get("result").asText();
                }
            }
        }
        throw new AssertionError("no test " + testId);
    }

    @Test
    void theCatalogListsBothSuitesAndSaysTheChecksAreStructural() throws Exception {
        JsonNode catalog = json("/ode/tests/catalog");
        assertEquals("receiving", catalog.get(0).get("id").asText());
        assertEquals("sending", catalog.get(1).get("id").asText());
        assertTrue(catalog.get(0).get("scope").asText().contains("not validated against FHIR profiles"));
        assertEquals("RCV-1.1", catalog.get(0).get("groups").get(0).get("tests").get(0).get("id").asText());
        assertEquals("SND-2.3", catalog.get(1).get("groups").get(1).get("tests").get(2).get("id").asText());
    }

    @Test
    void aReceivedReferralIsJudgedTestByTest() throws Exception {
        String id = UcStubs.M.readTree(mvc.perform(post("/ode/admin/load-sample?useCase=uc07").header("Authorization", AUTH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        JsonNode run = json("/ode/tests/receiving/" + id);
        assertEquals("receiving", run.get("suite").asText());
        assertEquals("REF-2026-UC07-001", run.get("referralId").asText());
        for (String pass : new String[] {"RCV-1.1", "RCV-1.2", "RCV-1.3", "RCV-1.4", "RCV-1.5", "RCV-2.1", "RCV-2.2", "RCV-4.1"}) {
            assertEquals("pass", result(run, pass), pass);
        }
        // the signature is never verified here, and the server's own sample called no sender
        assertEquals("skip", result(run, "RCV-2.5"));
        assertEquals("skip", result(run, "RCV-3.2"));
        assertEquals(0, run.get("summary").get("fail").asInt(), run.toPrettyString());
        assertTrue(run.get("notes").toString().contains("SAMPLE_LOADED_LOCALLY"));

        JsonNode list = json("/ode/tests/receiving");
        assertEquals(id, list.get(0).get("subjectId").asText());
        mvc.perform(get("/ode/tests/receiving/00000000-0000-0000-0000-000000000000").header("Authorization", AUTH)).andExpect(status().isNotFound());
        mvc.perform(get("/ode/tests/receiving/" + id)).andExpect(status().isUnauthorized());
    }

    @Test
    void aSentReferralWaitsForThePullAndPassesOnceEveryImageIsCollected() throws Exception {
        JsonNode sent = send("tester-a", receiver.baseUrl());
        String sendId = sent.get("sendId").asText();
        String manifestId = sent.get("manifestId").asText();

        JsonNode before = json("/ode/tests/sending/" + sendId);
        assertEquals("pass", result(before, "SND-1.1"));
        assertEquals("pass", result(before, "SND-1.2"));
        assertEquals("pass", result(before, "SND-1.3"));
        assertEquals("wait", result(before, "SND-2.1"));
        assertEquals("wait", result(before, "SND-2.3"));

        // a refused token request that claims nothing is not pinned on this recipient
        mvc.perform(post("/arex/auth/token").contentType("application/x-www-form-urlencoded").content("grant_type=password"))
                .andExpect(status().isBadRequest());
        assertEquals("wait", result(json("/ode/tests/sending/" + sendId), "SND-2.1"));

        // the recipient collects: a token (issued here directly, the signing is ArexTest's business) and each image
        String access = tokens.issue("tester-a", manifestId);
        pulls.tokenIssued("tester-a", manifestId);
        var entries = manifests.load(manifestId).orElseThrow().entries();
        mvc.perform(get("/arex/Binary/" + entries.get(0).binaryId()).header("Authorization", "Bearer " + access)).andExpect(status().isOk());
        JsonNode half = json("/ode/tests/sending/" + sendId);
        assertEquals("pass", result(half, "SND-2.1"));
        assertEquals("skip", result(half, "SND-2.2"));
        assertEquals("wait", result(half, "SND-2.3"));
        for (PerSendCopier.Entry e : entries.subList(1, entries.size())) {
            mvc.perform(get("/arex/Binary/" + e.binaryId()).header("Authorization", "Bearer " + access)).andExpect(status().isOk());
        }
        mvc.perform(get("/arex/List/" + manifestId).header("Authorization", "Bearer " + access)).andExpect(status().isOk());
        JsonNode done = json("/ode/tests/sending/" + sendId);
        assertEquals("pass", result(done, "SND-2.2"));
        assertEquals("pass", result(done, "SND-2.3"));
        assertEquals(0, done.get("summary").get("fail").asInt());
        assertEquals(0, done.get("summary").get("wait").asInt());
        // the log of pulls never holds the token
        assertFalse(Files.readString(dataDir.resolve("log").resolve("pulls.jsonl")).contains(access));
    }

    @Test
    void anUnreachableRecipientFailsDeliveryAndTheRestIsSkipped() throws Exception {
        JsonNode run = json("/ode/tests/sending/" + send("tester-down", "http://127.0.0.1:1/fhir").get("sendId").asText());
        assertEquals("fail", result(run, "SND-1.2"));
        assertEquals("skip", result(run, "SND-1.3"));
        assertEquals("skip", result(run, "SND-2.3"));
    }

    @Test
    void resultsExportAsCsvWithOneRowPerTest() throws Exception {
        String sendId = send("tester-a", receiver.baseUrl()).get("sendId").asText();
        mvc.perform(post("/ode/admin/load-sample?useCase=uc07").header("Authorization", AUTH)).andExpect(status().isOk());
        var one = mvc.perform(get("/ode/tests/sending/" + sendId + "/results.csv").header("Authorization", AUTH)).andExpect(status().isOk())
                .andReturn().getResponse();
        assertTrue(one.getContentType().startsWith("text/csv"));
        assertTrue(one.getHeader("Content-Disposition").contains("attachment"));
        String[] lines = one.getContentAsString(StandardCharsets.UTF_8).split("\r\n");
        assertEquals(7, lines.length);
        assertTrue(lines[0].contains("\"Test id\"") && lines[0].contains("\"Result\""));
        assertTrue(lines[1].contains("\"SND-1.1\"") && lines[1].contains("\"Pass\"") && lines[1].contains("Structural only"));

        String all = mvc.perform(get("/ode/tests/results.csv").header("Authorization", AUTH)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertTrue(all.contains("\"RCV-4.1\"") && all.contains("\"SND-2.3\""));
        mvc.perform(get("/ode/tests/results.csv")).andExpect(status().isUnauthorized());
    }

    @Test
    void aClosedReferralIsLoadedWithItsFilesAndJudgedOnClosingTheLoop() throws Exception {
        JsonNode receipt = UcStubs.M.readTree(mvc.perform(post("/ode/admin/load-sample?useCase=uc07&interaction=4").header("Authorization", AUTH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("REF-2026-UC07-001", receipt.get("referralId").asText());
        assertEquals(6, receipt.get("objects").size());
        for (JsonNode o : receipt.get("objects")) {
            assertEquals("saved", o.get("status").asText(), o.toString());
        }
        JsonNode run = json("/ode/tests/receiving/" + receipt.get("id").asText());
        for (String pass : new String[] {"RCV-1.4", "RCV-5.1", "RCV-5.2", "RCV-5.3", "RCV-5.4", "RCV-5.5", "RCV-5.6"}) {
            assertEquals("pass", result(run, pass), pass);
        }
        assertEquals(0, run.get("summary").get("fail").asInt(), run.toPrettyString());

        // an open referral has no closing-the-loop group
        String open = UcStubs.M.readTree(mvc.perform(post("/ode/admin/load-sample?useCase=uc07").header("Authorization", AUTH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("id").asText();
        assertFalse(json("/ode/tests/receiving/" + open).toString().contains("RCV-5.1"));
        mvc.perform(post("/ode/admin/load-sample?useCase=uc03&interaction=4").header("Authorization", AUTH)).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void uc04asClosedReferralBringsTheRadiographAfterTheRootCanalAndThePhotos() throws Exception {
        JsonNode receipt = UcStubs.M.readTree(mvc.perform(post("/ode/admin/load-sample?useCase=uc04a&interaction=4").header("Authorization", AUTH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("REF-2026-UC04A-001", receipt.get("referralId").asText());
        assertEquals("uc04a", receipt.get("useCase").asText());
        java.util.Map<String, String> lists = new java.util.TreeMap<>();
        for (JsonNode o : receipt.get("objects")) {
            assertEquals("saved", o.get("status").asText(), o.toString());
            assertTrue(o.get("viewable").asBoolean(), o.toString());
            lists.put(o.get("entryId").asText(), o.get("manifestId").asText());
        }
        assertEquals(java.util.Map.of("arex-entry-posttreatment-periapical", "arex-manifest-posttreatment",
                "arex-entry-photo-1", "arex-manifest-intraoral-photos", "arex-entry-photo-2", "arex-manifest-intraoral-photos"), lists);
        assertTrue(receipt.get("findings").toString().contains("UC04A interaction 4"));
        JsonNode run = json("/ode/tests/receiving/" + receipt.get("id").asText());
        assertEquals("pass", result(run, "RCV-5.1"));
        assertEquals(0, run.get("summary").get("fail").asInt(), run.toPrettyString());
    }

    @Test
    void thePracticesOwnVisitRecordIsServedBehindTheTokenAndKeptAfterTheFirstRead() throws Exception {
        JsonNode record = json("/ode/practice/uc07/record");
        assertEquals("Bundle", record.get("resourceType").asText());
        String all = record.toString();
        assertTrue(all.contains("consent-joe-castle-treatment") && all.contains("coverageeligibilityresponse-consult") && all.contains("eob-restorative-claims-sharing"));
        assertTrue(Files.isRegularFile(dataDir.resolve("practice-record").resolve("uc07-outref.json")));
        mvc.perform(get("/ode/practice/uc07/record")).andExpect(status().isUnauthorized());
    }

    private String uc03() throws IOException {
        try (var in = SuiteTest.class.getResourceAsStream("/outcome/uc03-interaction-01-bundle.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void theHieSeatTakesAUc03ReferralRecordsCustodyAndDeliversItToTheDentalReceiver() throws Exception {
        var response = mvc.perform(post("/hie/connie/fhir").header("Authorization", AUTH).contentType("application/fhir+json").content(uc03()))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertEquals("transaction-response", UcStubs.M.readTree(response.getContentAsString()).get("type").asText());
        JsonNode route = json("/ode/hie/routes").get(0);
        assertEquals(response.getHeader("X-Route-Id"), route.get("id").asText());
        assertEquals("Organization/org-nemg", route.get("sender").asText());
        assertEquals("Organization/org-cornell-scott", route.get("recipient").asText());
        assertEquals("delivered", route.get("outcome").asText());
        assertEquals("REF-2026-UC03-001", route.get("referralId").asText());

        // it is on the receiving side as a UC03 receipt, with the payload exactly as sent
        String receiptId = route.get("receiptId").asText();
        JsonNode receipt = json("/ode/receipts/" + receiptId);
        assertEquals("uc03", receipt.get("useCase").asText());
        assertEquals(44, receipt.get("hapiEntries").asInt());
        assertEquals(1, json("/ode/hie/routes?receiptId=" + receiptId).size());

        JsonNode run = json("/ode/tests/receiving/" + receiptId);
        assertEquals("pass", result(run, "RCV-1.4"));
        assertEquals("skip", result(run, "RCV-2.1"));
        assertEquals("pass", result(run, "RCV-6.1"));
        assertEquals("pass", result(run, "RCV-6.2"));
        assertEquals(0, run.get("summary").get("fail").asInt(), run.toPrettyString());
        mvc.perform(post("/hie/connie/fhir").contentType("application/fhir+json").content(uc03())).andExpect(status().isUnauthorized());
    }

    private String resource(String name) throws IOException {
        try (var in = SuiteTest.class.getResourceAsStream("/outcome/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void theHieSeatCarriesTheRecordsAheadOfTheVisitToTheDentist() throws Exception {
        var response = mvc.perform(post("/hie/connie/fhir").header("Authorization", AUTH).contentType("application/fhir+json")
                .content(resource("uc03-interaction-02-bundle.json"))).andExpect(status().isOk()).andReturn().getResponse();
        JsonNode routes = json("/ode/hie/routes");
        assertEquals(1, routes.size());
        JsonNode route = routes.get(0);
        assertEquals(response.getHeader("X-Route-Id"), route.get("id").asText());
        assertEquals("records", route.get("kind").asText());
        assertEquals("Bundle/bundle-preencounter-records", route.get("what").asText());
        assertEquals("Organization/org-nemg", route.get("sender").asText());
        assertEquals("Organization/org-cornell-scott", route.get("recipient").asText());
        assertEquals("uc03", json("/ode/receipts/" + route.get("receiptId").asText()).get("useCase").asText());
    }

    @Test
    void theHieSeatCarriesOneVisitsTwoSummariesToTwoRecipients() throws Exception {
        var response = mvc.perform(post("/hie/connie/fhir").header("Authorization", AUTH).contentType("application/fhir+json")
                .content(resource("uc03-interaction-04-bundle.json"))).andExpect(status().isOk()).andReturn().getResponse();
        JsonNode routes = json("/ode/hie/routes");
        assertEquals(2, routes.size());
        java.util.Map<String, String> whatByRecipient = new java.util.HashMap<>();
        for (JsonNode r : routes) {
            assertEquals("summary", r.get("kind").asText());
            assertEquals("delivered", r.get("outcome").asText());
            assertEquals("Organization/org-cornell-scott", r.get("sender").asText());
            assertTrue(response.getHeader("X-Route-Id").contains(r.get("id").asText()));
            whatByRecipient.put(r.get("recipient").asText(), r.get("what").asText());
        }
        assertEquals("ClinicalImpression/clinicalimpression-summary-pediatrician", whatByRecipient.get("Organization/org-nemg"));
        assertEquals("ClinicalImpression/clinicalimpression-summary-endocrinologist", whatByRecipient.get("Organization/org-yale-diabetes"));
        // each recipient has its own receipt, and the receiving tests judge the closed referral
        assertEquals(2, json("/ode/receipts").size());
        // the Bundle also holds the image list for the plan: neither doctor's side tries to collect it
        for (JsonNode r : routes) {
            JsonNode receipt = json("/ode/receipts/" + r.get("receiptId").asText());
            assertEquals(0, receipt.get("objects").size(), receipt.toString());
            assertTrue(receipt.get("findings").toString().contains("MANIFEST_FOR_ANOTHER_ORGANIZATION"));
        }
        JsonNode run = json("/ode/tests/receiving/" + routes.get(0).get("receiptId").asText());
        assertEquals("pass", result(run, "RCV-6.1"));
        assertEquals(0, run.get("summary").get("fail").asInt(), run.toPrettyString());

        // this server as the sender of the same step
        JsonNode sent = sendUc03("{\"step\":4}");
        assertEquals(2, sent.get("routes").size());
        mvc.perform(post("/ode/send/uc03").header("Authorization", AUTH).contentType("application/json").content("{\"step\":3}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void theHieSeatRefusesWhatItCannotRouteAndNeverPostsToAnUnregisteredAddress() throws Exception {
        // a referral for an organization nobody registered: refused, logged as no-route, nothing sent anywhere
        String elsewhere = uc03().replace("\"reference\": \"Organization/org-cornell-scott\"", "\"reference\": \"Organization/org-benecare\"");
        mvc.perform(post("/hie/connie/fhir").header("Authorization", AUTH).contentType("application/fhir+json").content(elsewhere))
                .andExpect(status().isUnprocessableEntity());
        assertEquals("no-route", json("/ode/hie/routes").get(0).get("outcome").asText());
        assertEquals(0, receiver.received.size());
        // not a Bundle, and a Bundle with no referral
        mvc.perform(post("/hie/connie/fhir").header("Authorization", AUTH).contentType("application/fhir+json").content("{\"resourceType\":\"Patient\"}"))
                .andExpect(status().isUnprocessableEntity());
        // the organizer's sample goes the same way
        JsonNode sample = UcStubs.M.readTree(mvc.perform(post("/ode/admin/route-sample?useCase=uc03").header("Authorization", AUTH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("delivered", sample.get("outcome").asText());
        assertEquals("this server", sample.get("deliveredTo").asText());
    }

    private JsonNode sendUc03(String body) throws Exception {
        return UcStubs.M.readTree(mvc.perform(post("/ode/send/uc03").header("Authorization", AUTH).contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void asTheUc03SenderThisServerReachesAPartnersReceiverThroughItsOwnHieSeat() throws Exception {
        JsonNode sent = sendUc03("{\"to\":\"tester-a\",\"targetBearerToken\":\"partner-secret\"}");
        assertEquals("this server", sent.get("through").asText());
        assertEquals("delivered", sent.get("route").get("outcome").asText());
        assertEquals("tester-a", sent.get("route").get("deliveredTo").asText());
        assertTrue(sent.get("route").get("receiptId").isNull());
        // the partner got the referral exactly as published, with its token, and nothing was filed on this server's receiving side
        assertEquals(1, receiver.received.size());
        assertEquals(uc03(), receiver.received.get(0).body());
        assertEquals("Bearer partner-secret", receiver.received.get(0).authorization());
        assertEquals(0, json("/ode/receipts").size());
        assertFalse(Files.readString(dataDir.resolve("log").resolve("hie-routes.jsonl")).contains("partner-secret"));
    }

    @Test
    void asTheUc03SenderThisServerPostsToAPartnersHie() throws Exception {
        JsonNode sent = sendUc03("{\"via\":\"tester-a\"}");
        assertEquals("tester-a", sent.get("through").asText());
        JsonNode record = sent.get("send");
        assertEquals("delivered", record.get("outcome").asText());
        assertEquals("uc03", record.get("useCase").asText());
        assertEquals(uc03(), receiver.received.get(0).body());
        assertEquals(0, json("/ode/hie/routes").size());
        // the sending tests judge it: delivery passes, and there are no images to collect
        JsonNode run = json("/ode/tests/sending/" + record.get("sendId").asText());
        assertEquals("pass", result(run, "SND-1.3"));
        assertEquals("skip", result(run, "SND-2.3"));
        assertEquals(0, run.get("summary").get("fail").asInt());
        assertEquals(0, run.get("summary").get("wait").asInt());
        // a partner's HIE decides where it goes: naming a receiver as well is refused, and an unknown system too
        mvc.perform(post("/ode/send/uc03").header("Authorization", AUTH).contentType("application/json").content("{\"via\":\"tester-a\",\"to\":\"tester-a\"}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/ode/send/uc03").header("Authorization", AUTH).contentType("application/json").content("{\"via\":\"nobody\"}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/ode/send/uc03").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
    }

    @Test
    void theUc03ReferralCanBeTroubleshotWithoutSending() throws Exception {
        JsonNode preview = UcStubs.M.readTree(mvc.perform(post("/ode/send/preview?useCase=uc03").header("Authorization", AUTH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode run = preview.get("run");
        assertEquals(0, run.get("summary").get("fail").asInt(), run.toPrettyString());
        assertEquals("skip", result(run, "OUT-3.1"));
        assertEquals("pass", result(run, "OUT-2.5"));
        assertEquals(44, preview.get("bundle").get("entry").size());
        assertEquals(0, receiver.received.size());
        assertEquals(uc03(), mvc.perform(get("/ode/hie/sample").header("Authorization", AUTH)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void beneCareHandsARequestToAPartnerRegisteredAsGainwell() throws Exception {
        String request;
        try (var in = SuiteTest.class.getResourceAsStream("/payer/uc03-interaction-03-bundle.json")) {
            request = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        var response = mvc.perform(post("/payer/benecare/fhir/Claim/$submit").header("Authorization", AUTH).contentType("application/fhir+json").content(request))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertTrue(response.getHeader("X-Assignment").startsWith("BC-ASSIGN-"));
        // the partner's Gainwell got the request unchanged at its Claim/$submit, and this server made no decision of its own
        assertEquals(1, receiver.received.size());
        assertTrue(receiver.received.get(0).path().endsWith("/Claim/$submit"));
        assertEquals(request, receiver.received.get(0).body());
        JsonNode assignment = json("/ode/payer/assignments").get(0);
        assertEquals("tester-gainwell", assignment.get("assignedTo").asText());
        assertEquals("assigned", assignment.get("outcome").asText());
        assertTrue(assignment.get("recordId").isNull());
        assertEquals(0, json("/ode/payer/prior-authorizations").size());
    }

    @Autowired
    org.ohia.facade.receive.ReceiptStore receiptStore;

    @Test
    void aCollectedAttachmentIsServedAsWhatItsBytesAre() throws Exception {
        byte[] pdf = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes(StandardCharsets.ISO_8859_1);
        byte[] note = "Clinical note. Tooth #9.".getBytes(StandardCharsets.UTF_8);
        byte[] page = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        String id = java.util.UUID.randomUUID().toString();
        // a receipt as it was written BEFORE documents were recognised: the PDF has no sniffed type
        var old = new org.ohia.facade.receive.Receipt.ReceiptObject("report", "report", "https://x.example/Binary/report", "application/pdf", pdf.length, "d", "saved", pdf.length, "d", null, false, "m1");
        var text = new org.ohia.facade.receive.Receipt.ReceiptObject("note", "note", "https://x.example/Binary/note", "text/plain", note.length, "d", "saved", note.length, "d", "text/plain", false, "m1");
        var html = new org.ohia.facade.receive.Receipt.ReceiptObject("page", "page", "https://x.example/Binary/page", "text/html", page.length, "d", "saved", page.length, "d", null, false, "m1");
        var lost = new org.ohia.facade.receive.Receipt.ReceiptObject("lost", "lost", "https://x.example/Binary/lost", "application/pdf", 9, "d", "not-pulled", 0, null, null, false, "m1");
        receiptStore.saveReceipt(new org.ohia.facade.receive.Receipt(id, java.time.Instant.now(), "REF-X", "m1", true, 1, null, null, null, null, List.of(),
                List.of(old, text, html, lost), List.of(), "uc04a", "complete"));
        receiptStore.saveImage(id, "report", pdf);
        receiptStore.saveImage(id, "note", note);
        receiptStore.saveImage(id, "page", page);

        JsonNode objects = json("/ode/receipts/" + id).get("objects");
        assertEquals("pdf", objects.get(0).get("kind").asText());
        assertEquals("text", objects.get(1).get("kind").asText());
        assertEquals("other", objects.get(2).get("kind").asText());
        assertTrue(objects.get(3).get("kind").isNull());

        var asPdf = mvc.perform(get("/ode/receipts/" + id + "/attachments/report").header("Authorization", AUTH)).andExpect(status().isOk()).andReturn().getResponse();
        assertEquals("application/pdf", asPdf.getContentType());
        assertTrue(asPdf.getHeader("Content-Disposition").startsWith("inline"));
        assertEquals("nosniff", asPdf.getHeader("X-Content-Type-Options"));
        assertTrue(mvc.perform(get("/ode/receipts/" + id + "/attachments/note").header("Authorization", AUTH)).andReturn().getResponse().getContentType().startsWith("text/plain"));
        // HTML is never served as a page: a forced download
        var asHtml = mvc.perform(get("/ode/receipts/" + id + "/attachments/page").header("Authorization", AUTH)).andExpect(status().isOk()).andReturn().getResponse();
        assertEquals("application/octet-stream", asHtml.getContentType());
        assertTrue(asHtml.getHeader("Content-Disposition").startsWith("attachment"));
        mvc.perform(get("/ode/receipts/" + id + "/attachments/lost").header("Authorization", AUTH)).andExpect(status().isNotFound());
        mvc.perform(get("/ode/receipts/" + id + "/attachments/report")).andExpect(status().isUnauthorized());
    }

    @Test
    void troubleshootingBuildsAndChecksTheReferralButSendsNothing() throws Exception {
        // nothing seeded yet: the preview loads the prepared data itself
        JsonNode preview = UcStubs.M.readTree(mvc.perform(post("/ode/send/preview?useCase=uc07").header("Authorization", AUTH))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertFalse(preview.get("sent").asBoolean());
        assertEquals("transaction", preview.get("bundle").get("type").asText());
        JsonNode run = preview.get("run");
        assertEquals("outgoing", run.get("suite").asText());
        assertEquals(0, run.get("summary").get("fail").asInt(), run.toPrettyString());
        assertEquals(14, run.get("summary").get("pass").asInt());
        assertEquals("pass", result(run, "OUT-3.3"));
        assertEquals("pass", result(run, "OUT-4.1"));
        // nothing left the server and nothing was recorded as sent
        assertEquals(0, receiver.received.size());
        assertEquals(0, json("/ode/sends").size());
        assertFalse(Files.exists(dataDir.resolve("manifests")) && Files.list(dataDir.resolve("manifests")).findAny().isPresent());

        String csv = mvc.perform(post("/ode/send/preview/results.csv?useCase=uc07").header("Authorization", AUTH)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(csv.contains("\"OUT-1.1\"") && csv.contains("troubleshooting, not sent"));
        mvc.perform(post("/ode/send/preview?useCase=uc07")).andExpect(status().isUnauthorized());
    }

    @Test
    void anOutgoingReferralWithAPieceMissingFailsThatCheck() throws Exception {
        com.fasterxml.jackson.databind.node.ObjectNode bundle = (com.fasterxml.jackson.databind.node.ObjectNode) UcStubs.M.readTree(
                mvc.perform(post("/ode/send/preview?useCase=uc07").header("Authorization", AUTH)).andReturn().getResponse().getContentAsString()).get("bundle");
        var entries = (com.fasterxml.jackson.databind.node.ArrayNode) bundle.get("entry");
        for (int i = entries.size() - 1; i >= 0; i--) {
            if ("Patient".equals(entries.get(i).path("resource").path("resourceType").asText())) {
                entries.remove(i);
            }
        }
        JsonNode run = springMapper.valueToTree(org.ohia.facade.suite.OutgoingSuite.run("uc07", "x", bundle, "https://facade.test", java.time.Instant.now()));
        assertEquals("fail", result(run, "OUT-1.4"));
        assertEquals("fail", result(run, "OUT-2.4"));
        assertEquals("pass", result(run, "OUT-2.1"));
    }

    @Test
    void aCellASpreadsheetWouldRunAsAFormulaIsMadeText() {
        assertEquals("\"'=HYPERLINK(\"\"http://x\"\")\"", SuiteCsv.cell("=HYPERLINK(\"http://x\")"));
        assertEquals("\"'@cmd\"", SuiteCsv.cell("@cmd"));
        assertEquals("\"plain, text\"", SuiteCsv.cell("plain, text"));
    }

    private static Path tempDir(String prefix) {
        try {
            return Files.createTempDirectory(prefix);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

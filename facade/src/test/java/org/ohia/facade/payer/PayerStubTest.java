package org.ohia.facade.payer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ohia.facade.receive.ReceivePullExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The payer stub for prior authorization (UC07 interaction 2), with the real Questionnaire, request Bundle and
 * supporting documents of the data repository (copied into src/test/resources/payer from ohia-test-data commit e7b7764).
 */
@SpringBootTest
@AutoConfigureMockMvc
class PayerStubTest {

    static final String TOKEN = "unit-test-token-123";
    static final String AUTH = "Bearer " + TOKEN;
    static final String SERVICE = "/cds-services/dentaquest-d3320-d2950-d2740-pa-check";
    static final Path dataDir = tempDir();
    static final ObjectMapper M = new ObjectMapper();
    static final Map<String, byte[]> overrides = new ConcurrentHashMap<>();
    static final HttpServer HOST;

    static {
        try {
            HOST = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            HOST.createContext("/", ex -> {
                String name = ex.getRequestURI().getPath().substring(ex.getRequestURI().getPath().lastIndexOf('/') + 1);
                byte[] body = ex.getRequestURI().getPath().startsWith("/payref/") ? overrides.getOrDefault(name, fixture(name)) : null;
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

    static byte[] fixture(String name) {
        try (var in = PayerStubTest.class.getResourceAsStream("/payer/" + name)) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("facade.api-token", () -> TOKEN);
        r.add("facade.data-dir", dataDir::toString);
        r.add("facade.public-base-url", () -> "https://ohia.test");
        r.add("facade.payer.data-base-url", () -> "http://127.0.0.1:" + HOST.getAddress().getPort());
        r.add("facade.payer.data-ref", () -> "payref");
        r.add("facade.payer.questionnaire", () -> "q/questionnaire-dentaquest-d3320-d2950-d2740-pa-dtr.json");
        r.add("facade.payer.sample-bundle", () -> "i2/interaction-02-bundle.json");
        r.add("facade.payer.ctdhp-questionnaire", () -> "q/questionnaire-ctdhp-d4341-pa-dtr.json");
        r.add("facade.payer.ctdhp-sample-bundle", () -> "i3/uc03-interaction-03-bundle.json");
        r.add("facade.payer.ctdhp-sample-payloads.arex-entry-pa-bitewing-right", () -> "p/radiograph-pa-bitewing.png");
        r.add("facade.payer.ctdhp-sample-payloads.arex-entry-pa-bitewing-left", () -> "p/radiograph-pa-bitewing.png");
        r.add("facade.payer.sample-payloads.arex-entry-pa-periapical", () -> "p/radiograph-pa-periapical.png");
        r.add("facade.payer.sample-payloads.arex-entry-pa-bitewing", () -> "p/radiograph-pa-bitewing.png");
        r.add("facade.payer.sample-payloads.arex-entry-pa-narrative", () -> "p/clinical-note-pa-narrative.txt");
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ReceivePullExecutor pulls;

    @BeforeEach
    void clean() throws Exception {
        for (int i = 0; i < 600 && !pulls.idle(); i++) {
            Thread.sleep(50);
        }
        overrides.clear();
        Path payer = dataDir.resolve("payer");
        if (Files.exists(payer)) {
            try (Stream<Path> s = Files.walk(payer)) {
                s.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            }
        }
    }

    // ------------------------------------------------------------------ CRD

    private static String hook(String... codes) {
        StringBuilder details = new StringBuilder();
        for (int i = 1; i < codes.length; i++) {
            details.append(i > 1 ? "," : "").append("{\"coding\":[{\"system\":\"http://www.ada.org/cdt\",\"code\":\"").append(codes[i]).append("\"}]}");
        }
        return "{\"hook\":\"order-sign\",\"hookInstance\":\"d1577c69-dfbe-44ad-ba6d-3e05e953b2ea\",\"context\":{\"userId\":\"PractitionerRole/x\",\"patientId\":\"p1\",\"draftOrders\":{\"resourceType\":\"Bundle\",\"entry\":["
                + "{\"resource\":{\"resourceType\":\"ServiceRequest\",\"id\":\"sr1\",\"status\":\"draft\",\"intent\":\"order\",\"code\":{\"coding\":[{\"system\":\"http://www.ada.org/cdt\",\"code\":\"" + codes[0] + "\"}]},"
                + "\"orderDetail\":[" + details + "]}}]}},\"prefetch\":{\"coverage\":{\"resourceType\":\"Bundle\",\"entry\":[{\"resource\":{\"resourceType\":\"Coverage\",\"id\":\"cov1\"}}]}}}";
    }

    @Test
    void discoveryIsOpenAndNamesTheFirstPlansService() throws Exception {
        mvc.perform(get("/cds-services")).andExpect(status().isOk()).andExpect(jsonPath("$.services.length()").value(2))
                .andExpect(jsonPath("$.services[0].hook").value("order-sign")).andExpect(jsonPath("$.services[0].id").value("dentaquest-d3320-d2950-d2740-pa-check"));
    }

    @Test
    void anOrderForTheThreeProceduresGetsTheCardAndTheCoverageInformationOnTheOrder() throws Exception {
        JsonNode out = M.readTree(mvc.perform(post(SERVICE).header("Authorization", AUTH).contentType("application/json").content(hook("D3320", "D2950", "D2740")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1, out.get("cards").size());
        assertEquals("Prior authorization required: D2740, D2950, D3320", out.get("cards").get(0).get("summary").asText());
        assertEquals("warning", out.get("cards").get(0).get("indicator").asText());
        assertTrue(out.get("cards").get(0).get("summary").asText().length() <= 140, "CDS Hooks limits a card summary to 140 characters");
        JsonNode action = out.get("systemActions").get(0);
        assertEquals("update", action.get("type").asText());
        assertEquals("sr1", action.get("resource").get("id").asText());
        Map<String, String> parts = new java.util.HashMap<>();
        JsonNode ext = action.get("resource").get("extension").get(0);
        assertEquals("http://hl7.org/fhir/us/davinci-crd/StructureDefinition/ext-coverage-information", ext.get("url").asText());
        ext.get("extension").forEach(p -> parts.put(p.get("url").asText(), p.has("valueCode") ? p.get("valueCode").asText() : p.toString()));
        assertEquals("covered", parts.get("covered"));
        assertEquals("auth-needed", parts.get("pa-needed"));
        assertEquals("clinical", parts.get("doc-needed"));
        assertTrue(parts.get("coverage").contains("Coverage/cov1") && parts.get("questionnaire").contains("questionnaire-dentaquest-d3320-d2950-d2740-pa-dtr"));
        assertTrue(parts.containsKey("date") && parts.containsKey("coverage-assertion-id"), "date and coverage-assertion-id are required by the extension");
    }

    /** Controls: an order with none of the three codes gets no card; without a prefetched Coverage the order is not annotated. */
    @Test
    void anOtherOrderGetsNoCardAndNoPrefetchedCoverageMeansNoSystemAction() throws Exception {
        mvc.perform(post(SERVICE).header("Authorization", AUTH).contentType("application/json").content(hook("D0120")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cards").isEmpty()).andExpect(jsonPath("$.systemActions").doesNotExist());
        String noCoverage = hook("D2740").replaceFirst(",\"prefetch\":.*", "}");
        mvc.perform(post(SERVICE).header("Authorization", AUTH).contentType("application/json").content(noCoverage))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cards.length()").value(1)).andExpect(jsonPath("$.systemActions").doesNotExist());
    }

    @Test
    void aCallThatIsNotOrderSignOrHasNoOrdersIsRefusedAndTheServiceNeedsTheToken() throws Exception {
        mvc.perform(post(SERVICE).header("Authorization", AUTH).contentType("application/json").content("{\"hook\":\"patient-view\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(SERVICE).header("Authorization", AUTH).contentType("application/json").content("{\"hook\":\"order-sign\",\"context\":{}}")).andExpect(status().isBadRequest());
        mvc.perform(post(SERVICE).header("Authorization", AUTH).contentType("application/json").content("not json")).andExpect(status().isBadRequest());
        mvc.perform(post(SERVICE).contentType("application/json").content(hook("D3320"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/cds-services/other").header("Authorization", AUTH).contentType("application/json").content(hook("D3320"))).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ DTR

    @Test
    void theQuestionnaireIsServedByIdByUrlAndAsAPackage() throws Exception {
        String url = "https://dentaquest.example.org/fhir/Questionnaire/questionnaire-dentaquest-d3320-d2950-d2740-pa-dtr";
        mvc.perform(get("/payer/fhir/Questionnaire/questionnaire-dentaquest-d3320-d2950-d2740-pa-dtr").header("Authorization", AUTH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.item.length()").value(8));
        mvc.perform(get("/payer/fhir/Questionnaire").param("url", url).header("Authorization", AUTH)).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/payer/fhir/Questionnaire").param("url", "https://other.example.org/q").header("Authorization", AUTH)).andExpect(jsonPath("$.total").value(0));
        mvc.perform(post("/payer/fhir/Questionnaire/$questionnaire-package").header("Authorization", AUTH).contentType("application/fhir+json")
                .content("{\"resourceType\":\"Parameters\",\"parameter\":[{\"name\":\"questionnaire\",\"valueCanonical\":\"" + url + "\"}]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.parameter[0].name").value("PackageBundle")).andExpect(jsonPath("$.parameter[0].resource.type").value("collection"))
                .andExpect(jsonPath("$.parameter[0].resource.entry[0].resource.resourceType").value("Questionnaire"));
        mvc.perform(post("/payer/fhir/Questionnaire/$questionnaire-package").header("Authorization", AUTH).contentType("application/fhir+json")
                .content("{\"resourceType\":\"Parameters\",\"parameter\":[{\"name\":\"questionnaire\",\"valueCanonical\":\"https://other.example.org/q\"}]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.parameter[0].name").value("outcome"));
        mvc.perform(get("/payer/fhir/Questionnaire/nope").header("Authorization", AUTH)).andExpect(status().isNotFound());
        mvc.perform(get("/payer/fhir/Questionnaire")).andExpect(status().isUnauthorized());
        mvc.perform(get("/payer/fhir/metadata")).andExpect(status().isOk()).andExpect(jsonPath("$.resourceType").value("CapabilityStatement"));
    }

    // ------------------------------------------------------------------ PAS and the plan's records

    private JsonNode loadSample() throws Exception {
        return M.readTree(mvc.perform(post("/ode/admin/load-sample-pa").header("Authorization", AUTH)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void theSampleRequestIsApprovedInFullWithThreeLinesAndItsDocumentsAreOnFile() throws Exception {
        JsonNode record = loadSample();
        assertEquals("sample", record.get("source").asText());
        assertEquals("PA-REQ-2026-UC07-001", record.get("requestId").asText());
        assertEquals("TX-DQ-PA-2026-061204", record.get("preAuthRef").asText(), "the sample keeps the number the UC07 data gives it, so the later claims match");
        assertEquals("complete", record.get("state").asText());
        assertEquals("[\"D3320\",\"D2950\",\"D2740\"]", record.get("codes").toString());
        assertEquals("2900000185", record.get("practiceNpi").asText());
        assertTrue(record.get("memberIds").toString().contains("TX-MCD-0038211"));
        assertEquals(java.time.LocalDate.parse(record.get("validFrom").asText()).plusDays(180).toString(), record.get("validTo").asText());
        assertEquals(3, record.get("documents").size());
        String id = record.get("id").asText();
        int images = 0;
        for (JsonNode d : record.get("documents")) {
            assertEquals("saved", d.get("status").asText(), d.toString());
            assertEquals(d.get("declaredSha256").asText(), d.get("sha256").asText());
            images += d.get("viewable").asBoolean() ? 1 : 0;
            var served = mvc.perform(get("/ode/payer/prior-authorizations/" + id + "/documents/" + d.get("fileKey").asText()).header("Authorization", AUTH)).andExpect(status().isOk()).andReturn().getResponse();
            String name = d.get("entryId").asText().equals("arex-entry-pa-narrative") ? "clinical-note-pa-narrative.txt" : "radiograph-pa-" + d.get("entryId").asText().substring("arex-entry-pa-".length()) + ".png";
            assertArrayEquals(fixture(name), served.getContentAsByteArray());
            assertEquals(d.get("viewable").asBoolean() ? "image/png" : "text/plain;charset=UTF-8", served.getContentType());
        }
        assertEquals(2, images);
        JsonNode response = M.readTree(mvc.perform(get("/ode/payer/prior-authorizations/" + id + "/response").header("Authorization", AUTH)).andReturn().getResponse().getContentAsString());
        JsonNode cr = response.get("entry").get(0).get("resource");
        assertEquals("ClaimResponse", cr.get("resourceType").asText());
        assertEquals("complete", cr.get("outcome").asText());
        assertEquals(3, cr.get("item").size());
        for (JsonNode item : cr.get("item")) {
            assertTrue(item.toString().contains("\"code\":\"A1\""), "each line is certified in total");
        }
        assertTrue(cr.get("disposition").asText().contains("not a guarantee of payment"));
        // the plan's list, and the lookup the practice's screen uses
        mvc.perform(get("/ode/payer/prior-authorizations").header("Authorization", AUTH)).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/ode/payer/prior-authorizations?memberId=TX-MCD-0038211").header("Authorization", AUTH)).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/ode/payer/prior-authorizations?memberId=SOMEONE-ELSE").header("Authorization", AUTH)).andExpect(jsonPath("$.length()").value(0));
        // the record must say what kind of decision this was
        assertTrue(record.get("notes").toString().contains("fixed-answer stub") && record.get("notes").toString().contains("No practice submitted it"));
    }

    private ObjectNode partnerRequest() throws IOException {
        JsonNode source = M.readTree(fixture("interaction-02-bundle.json"));
        ObjectNode b = M.createObjectNode();
        b.put("resourceType", "Bundle");
        b.put("type", "collection");
        for (String type : new String[] {"Claim", "Patient", "Organization", "Coverage"}) {
            for (JsonNode e : source.get("entry")) {
                if (type.equals(e.get("resource").get("resourceType").asText())) {
                    b.withArray("entry").addObject().set("resource", e.get("resource").deepCopy());
                }
            }
        }
        ObjectNode claim = (ObjectNode) b.get("entry").get(0).get("resource");
        ((ObjectNode) claim.get("identifier").get(1)).put("value", "PA-REQ-PARTNER-7");
        return b;
    }

    @Test
    void aPartnersRequestIsAnsweredAtOnceWithAPasResponseAndItsOwnNumber() throws Exception {
        ObjectNode request = partnerRequest();
        var result = mvc.perform(post("/payer/fhir/Claim/$submit").header("Authorization", AUTH).contentType("application/fhir+json").content(request.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resourceType").value("Bundle")).andExpect(jsonPath("$.entry[0].resource.resourceType").value("ClaimResponse"))
                .andExpect(jsonPath("$.entry[0].resource.outcome").value("complete")).andExpect(jsonPath("$.entry[0].resource.item.length()").value(3)).andReturn().getResponse();
        JsonNode cr = M.readTree(result.getContentAsString()).get("entry").get(0).get("resource");
        assertTrue(cr.get("preAuthRef").asText().startsWith("TX-DQ-PA-TEST-"), cr.get("preAuthRef").asText());
        assertEquals("PA-REQ-PARTNER-7", M.readTree(mvc.perform(get("/ode/payer/prior-authorizations/" + result.getHeader("X-Prior-Authorization-Record")).header("Authorization", AUTH))
                .andReturn().getResponse().getContentAsString()).get("requestId").asText());
        // kept exactly as sent
        assertArrayEquals(request.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                mvc.perform(get("/ode/payer/prior-authorizations/" + result.getHeader("X-Prior-Authorization-Record") + "/request").header("Authorization", AUTH)).andReturn().getResponse().getContentAsByteArray());
    }

    /** Controls: what is not a prior-authorization request is refused with an OperationOutcome and nothing is filed. */
    @Test
    void aBodyThatIsNotAPriorAuthorizationRequestIsRefusedAndNothingIsFiled() throws Exception {
        ObjectNode claimUse = partnerRequest();
        ((ObjectNode) claimUse.get("entry").get(0).get("resource")).put("use", "claim");
        ObjectNode noItems = partnerRequest();
        ((ObjectNode) noItems.get("entry").get(0).get("resource")).remove("item");
        for (String body : new String[] {"not json", "{\"resourceType\":\"Claim\"}", "{\"resourceType\":\"Bundle\",\"entry\":[{\"resource\":{\"resourceType\":\"Patient\",\"id\":\"p\"}}]}", claimUse.toString(), noItems.toString()}) {
            mvc.perform(post("/payer/fhir/Claim/$submit").header("Authorization", AUTH).contentType("application/fhir+json").content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.resourceType").value("OperationOutcome"));
        }
        mvc.perform(post("/payer/fhir/Claim/$submit").contentType("application/fhir+json").content(partnerRequest().toString())).andExpect(status().isUnauthorized());
        mvc.perform(get("/ode/payer/prior-authorizations").header("Authorization", AUTH)).andExpect(jsonPath("$.length()").value(0));
    }

    /** Control: a supporting document that does not match its published digest is not kept, and the record says so. */
    @Test
    void aSampleDocumentThatDoesNotMatchItsDigestIsNotKept() throws Exception {
        overrides.put("radiograph-pa-bitewing.png", "tampered".getBytes());
        JsonNode record = loadSample();
        for (JsonNode d : record.get("documents")) {
            boolean bad = d.get("entryId").asText().equals("arex-entry-pa-bitewing");
            assertEquals(bad ? "digest-mismatch" : "saved", d.get("status").asText());
            assertEquals(bad, d.get("fileKey").isNull());
        }
        mvc.perform(get("/ode/payer/prior-authorizations/" + record.get("id").asText() + "/documents/arex-entry-pa-bitewing").header("Authorization", AUTH)).andExpect(status().isNotFound());
        assertFalse(record.get("documents").toString().contains("tampered"));
    }

    @Test
    void thePlansRecordsNeedTheTokenAndAnUnknownOneIsNotFound() throws Exception {
        JsonNode record = loadSample();
        String id = record.get("id").asText();
        for (String path : new String[] {"/ode/payer/prior-authorizations", "/ode/payer/prior-authorizations/" + id, "/ode/payer/prior-authorizations/" + id + "/request"}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        mvc.perform(get("/ode/payer/prior-authorizations/00000000-0000-0000-0000-000000000000").header("Authorization", AUTH)).andExpect(status().isNotFound());
        mvc.perform(get("/ode/payer/prior-authorizations/" + id + "/documents/record.json").header("Authorization", AUTH)).andExpect(status().isNotFound());
        mvc.perform(get("/ode/payer/prior-authorizations/" + id + "/other").header("Authorization", AUTH)).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ the second plan (Connecticut HUSKY dental, UC03 interaction 3)

    @Test
    void theSecondPlanHasItsOwnRuleAndAnOrderForItsProcedureGetsItsCard() throws Exception {
        JsonNode services = M.readTree(mvc.perform(get("/cds-services")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("services");
        assertEquals(2, services.size());
        assertEquals("ctdhp-d4341-pa-check", services.get(1).get("id").asText());

        JsonNode answer = M.readTree(mvc.perform(post("/cds-services/ctdhp-d4341-pa-check").header("Authorization", AUTH).contentType("application/json").content(hook("D4341")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1, answer.get("cards").size());
        assertTrue(answer.get("cards").get(0).get("summary").asText().contains("D4341"));
        assertTrue(answer.get("cards").get(0).get("source").get("label").asText().contains("HUSKY"));
        assertTrue(answer.toString().contains("https://ctdhp.example.org/fhir/Questionnaire/questionnaire-ctdhp-d4341-pa-dtr"));
        // each plan answers for its own procedures only
        assertEquals(0, M.readTree(mvc.perform(post("/cds-services/ctdhp-d4341-pa-check").header("Authorization", AUTH).contentType("application/json").content(hook("D3320")))
                .andReturn().getResponse().getContentAsString()).get("cards").size());
        assertEquals(0, M.readTree(mvc.perform(post("/cds-services/" + CoverageRequirements.SERVICE_ID).header("Authorization", AUTH).contentType("application/json").content(hook("D4341")))
                .andReturn().getResponse().getContentAsString()).get("cards").size());

        // its questionnaire: by id, and as a package by the address the card gave
        mvc.perform(get("/payer/fhir/Questionnaire/questionnaire-ctdhp-d4341-pa-dtr").header("Authorization", AUTH)).andExpect(status().isOk());
        String pack = mvc.perform(post("/payer/fhir/Questionnaire/$questionnaire-package").header("Authorization", AUTH).contentType("application/fhir+json")
                .content("{\"resourceType\":\"Parameters\",\"parameter\":[{\"name\":\"questionnaire\",\"valueCanonical\":\"https://ctdhp.example.org/fhir/Questionnaire/questionnaire-ctdhp-d4341-pa-dtr\"}]}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(pack.contains("PackageBundle") && pack.contains("questionnaire-ctdhp-d4341-pa-dtr"));
        assertEquals(2, M.readTree(mvc.perform(get("/payer/fhir/Questionnaire").header("Authorization", AUTH)).andReturn().getResponse().getContentAsString()).get("total").asInt());
    }

    @Test
    void theSecondPlansSampleIsApprovedWithItsPublishedNumberAndShowsIntakeThenDecision() throws Exception {
        JsonNode record = M.readTree(mvc.perform(post("/ode/admin/load-sample-pa?plan=ctdhp").header("Authorization", AUTH)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals("ctdhp", record.get("plan").asText());
        assertEquals("PA-REQ-2026-UC03-001", record.get("requestId").asText());
        assertEquals("CT-HUSKYB-PA-2026-00318", record.get("preAuthRef").asText());
        assertEquals(2, record.get("hops").size());
        assertTrue(record.get("hops").get(0).asText().contains("BeneCare") && record.get("hops").get(1).asText().contains("Gainwell"));
        assertTrue(record.get("hops").get(0).asText().contains("BC-ASSIGN-"));
        assertTrue(record.get("notes").toString().contains("separate addresses"));
        assertEquals(java.time.LocalDate.parse(record.get("validFrom").asText()).plusDays(91).toString(), record.get("validTo").asText());
        assertEquals(List.of("D4341", "D4341"), M.convertValue(record.get("codes"), List.class));
        // both bitewings are on file with the plan
        assertEquals(2, record.get("documents").size());
        for (JsonNode d : record.get("documents")) {
            assertEquals("saved", d.get("status").asText(), d.toString());
        }
        // the first plan's sample is unchanged, and an unknown plan is refused
        assertEquals("dentaquest", loadSample().get("plan").asText());
        mvc.perform(post("/ode/admin/load-sample-pa?plan=other").header("Authorization", AUTH)).andExpect(status().isUnprocessableEntity());
        assertEquals(2, M.readTree(mvc.perform(get("/ode/payer/plans").header("Authorization", AUTH)).andReturn().getResponse().getContentAsString()).size());
    }

    @Test
    void beneCareAssignsARequestAndGainwellApprovesItAtSeparateAddresses() throws Exception {
        String request = new String(fixture("uc03-interaction-03-bundle.json"), java.nio.charset.StandardCharsets.UTF_8);
        var response = mvc.perform(post("/payer/benecare/fhir/Claim/$submit").header("Authorization", AUTH).contentType("application/fhir+json").content(request))
                .andExpect(status().isOk()).andReturn().getResponse();
        String number = response.getHeader("X-Assignment");
        assertTrue(number.startsWith("BC-ASSIGN-"));
        assertTrue(response.getContentAsString().contains("ClaimResponse") && response.getContentAsString().contains("CT-HUSKYB-PA-2026-00318"));
        // BeneCare's own log holds the assignment; the decision record is Gainwell's and names the assignment
        JsonNode assignment = M.readTree(mvc.perform(get("/ode/payer/assignments").header("Authorization", AUTH)).andReturn().getResponse().getContentAsString()).get(0);
        assertEquals(number, assignment.get("number").asText());
        assertEquals("this server's Gainwell seat", assignment.get("assignedTo").asText());
        JsonNode record = M.readTree(mvc.perform(get("/ode/payer/prior-authorizations/" + response.getHeader("X-Prior-Authorization-Record")).header("Authorization", AUTH))
                .andReturn().getResponse().getContentAsString());
        assertTrue(record.get("hops").get(0).asText().contains(number));
        assertTrue(record.get("hops").get(1).asText().startsWith("Approved by Gainwell"));

        // straight to Gainwell (a partner playing BeneCare would do this): approved, and the record says BeneCare here did not assign it
        var direct = mvc.perform(post("/payer/gainwell/fhir/Claim/$submit").header("Authorization", AUTH).contentType("application/fhir+json").content(request))
                .andExpect(status().isOk()).andReturn().getResponse();
        JsonNode straight = M.readTree(mvc.perform(get("/ode/payer/prior-authorizations/" + direct.getHeader("X-Prior-Authorization-Record")).header("Authorization", AUTH))
                .andReturn().getResponse().getContentAsString());
        assertTrue(straight.get("hops").get(0).asText().startsWith("Not assigned by BeneCare"));
        assertEquals(1, M.readTree(mvc.perform(get("/ode/payer/assignments").header("Authorization", AUTH)).andReturn().getResponse().getContentAsString()).size());

        // each party takes its own plan's requests only, and both need the token
        String other = partnerRequest().toString();
        mvc.perform(post("/payer/benecare/fhir/Claim/$submit").header("Authorization", AUTH).contentType("application/fhir+json").content(other)).andExpect(status().isBadRequest());
        mvc.perform(post("/payer/gainwell/fhir/Claim/$submit").header("Authorization", AUTH).contentType("application/fhir+json").content(other)).andExpect(status().isBadRequest());
        mvc.perform(post("/payer/benecare/fhir/Claim/$submit").contentType("application/fhir+json").content(request)).andExpect(status().isUnauthorized());
        mvc.perform(post("/payer/gainwell/fhir/Claim/$submit").contentType("application/fhir+json").content(request)).andExpect(status().isUnauthorized());
        mvc.perform(get("/ode/payer/assignments")).andExpect(status().isUnauthorized());
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("facade-test-payer-stub");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

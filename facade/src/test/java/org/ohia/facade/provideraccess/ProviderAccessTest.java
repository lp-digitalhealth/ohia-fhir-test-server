package org.ohia.facade.provideraccess;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The plan's Provider Access base (UC07 interaction 2), with the real bundle of the data repository (copied into
 * src/test/resources/provider-access from ohia-test-data commit eaa12c8). The practice that holds the member on its
 * attribution list sees the member, coverage and the two claims without amounts; any other practice sees nothing.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ProviderAccessTest {

    static final String TOKEN = "unit-test-token-123";
    static final String BASE = "/provider-access/fhir";
    static final String GARCIA_PRACTICE = "2936518473";
    static final String OTHER_PRACTICE = "1720384753"; // a real-looking NPI that is on no list here
    static final Path dataDir = tempDir();
    static final ObjectMapper M = new ObjectMapper();
    static volatile byte[] served;
    static final HttpServer HOST;

    static {
        try {
            HOST = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            HOST.createContext("/", ex -> {
                byte[] body = ex.getRequestURI().getPath().equals("/paref/pa/provider-access-bundle.json") ? served : null;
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
        r.add("facade.public-base-url", () -> "https://ohia.test");
        r.add("facade.provider-access.data-base-url", () -> "http://127.0.0.1:" + HOST.getAddress().getPort());
        r.add("facade.provider-access.data-ref", () -> "paref");
        r.add("facade.provider-access.bundle", () -> "pa/provider-access-bundle.json");
    }

    @Autowired
    MockMvc mvc;

    static byte[] real() {
        try (var in = ProviderAccessTest.class.getResourceAsStream("/provider-access/provider-access-bundle.json")) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @BeforeEach
    void load() throws Exception {
        served = real();
        mvc.perform(post("/ode/admin/seed-provider-access").header("Authorization", "Bearer " + TOKEN)).andExpect(status().isOk())
                .andExpect(jsonPath("$.resources").value(10)).andExpect(jsonPath("$.countsByType.ExplanationOfBenefit").value(2)).andExpect(jsonPath("$.countsByType.Group").value(1));
    }

    private MockHttpServletRequestBuilder as(String npi, String path) {
        MockHttpServletRequestBuilder b = get(BASE + path).header("Authorization", "Bearer " + TOKEN);
        return npi == null ? b : b.header("X-Requesting-Provider-NPI", npi);
    }

    @Test
    void theAttributedPracticeFindsItsListTheMemberTheCoverageAndBothClaims() throws Exception {
        mvc.perform(as(GARCIA_PRACTICE, "/Group?identifier=http://hl7.org/fhir/sid/us-npi|" + GARCIA_PRACTICE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.entry[0].resource.member[0].entity.reference").value("Patient/patient-joe-castle-payer"));
        mvc.perform(as(GARCIA_PRACTICE, "/Patient?identifier=http://texas.medicaid.gov/beneficiary|TX-MCD-0038211")).andExpect(jsonPath("$.total").value(1));
        mvc.perform(as(GARCIA_PRACTICE, "/Coverage?beneficiary=Patient/patient-joe-castle-payer")).andExpect(jsonPath("$.total").value(1));
        mvc.perform(as(GARCIA_PRACTICE, "/ExplanationOfBenefit?patient=patient-joe-castle-payer")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.entry[0].fullUrl").value("https://ohia.test/provider-access/fhir/ExplanationOfBenefit/eob-recall-visit-2025-07-c4bb-basis"));
        mvc.perform(as(GARCIA_PRACTICE, "/Practitioner/pract-mary-parker-payer")).andExpect(status().isOk());
    }

    @Test
    void whatComesBackCarriesNoAmounts() throws Exception {
        String body = mvc.perform(as(GARCIA_PRACTICE, "/ExplanationOfBenefit?patient=patient-joe-castle-payer")).andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("\"amount\"") || body.contains("\"currency\"") || body.contains("\"total\":["), "a claim returned to a provider must carry no amounts");
    }

    /** Control: the same questions from a practice that does not hold the member get nothing, and reads say not found. */
    @Test
    void aPracticeThatDoesNotHoldTheMemberSeesNothing() throws Exception {
        for (String q : new String[] {"/Group", "/Patient", "/Patient?identifier=http://texas.medicaid.gov/beneficiary|TX-MCD-0038211", "/Coverage", "/ExplanationOfBenefit", "/Organization", "/Practitioner"}) {
            mvc.perform(as(OTHER_PRACTICE, q)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.entry").isEmpty());
        }
        for (String r : new String[] {"/Patient/patient-joe-castle-payer", "/ExplanationOfBenefit/eob-recall-visit-2026-01-c4bb-basis", "/Group/group-restorative-dental-tx-attribution-payer",
                "/Coverage/coverage-joe-castle-dentaquest-payer", "/Organization/org-dentaquest-tx-payer"}) {
            mvc.perform(as(OTHER_PRACTICE, r)).andExpect(status().isNotFound()).andExpect(jsonPath("$.resourceType").value("OperationOutcome"));
        }
    }

    @Test
    void aCallerThatDoesNotNameItsPracticeIsRefused() throws Exception {
        mvc.perform(as(null, "/Patient")).andExpect(status().isForbidden()).andExpect(jsonPath("$.issue[0].code").value("forbidden"));
        mvc.perform(as("12345", "/Patient")).andExpect(status().isForbidden());
        mvc.perform(as("29365184731", "/ExplanationOfBenefit/eob-recall-visit-2026-01-c4bb-basis")).andExpect(status().isForbidden());
    }

    @Test
    void theTokenIsNeededTheStatementIsOpenAndNothingCanBeWritten() throws Exception {
        mvc.perform(get(BASE + "/Patient").header("X-Requesting-Provider-NPI", GARCIA_PRACTICE)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.resourceType").value("OperationOutcome"));
        mvc.perform(get(BASE + "/Patient").header("X-Requesting-Provider-NPI", GARCIA_PRACTICE).header("Authorization", "Bearer wrong")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/metadata")).andExpect(status().isOk()).andExpect(jsonPath("$.resourceType").value("CapabilityStatement"))
                .andExpect(jsonPath("$.implementation.url").value("https://ohia.test/provider-access/fhir"));
        mvc.perform(post(BASE + "/Patient").header("Authorization", "Bearer " + TOKEN).header("X-Requesting-Provider-NPI", GARCIA_PRACTICE)
                .contentType("application/fhir+json").content("{\"resourceType\":\"Patient\"}")).andExpect(status().is4xxClientError());
        mvc.perform(post("/ode/admin/seed-provider-access")).andExpect(status().isUnauthorized());
    }

    @Test
    void anUnknownTypeOrSearchParameterIsRefusedNotIgnored() throws Exception {
        mvc.perform(as(GARCIA_PRACTICE, "/Claim")).andExpect(status().isNotFound());
        mvc.perform(as(GARCIA_PRACTICE, "/Group?member=Patient/patient-joe-castle-payer")).andExpect(status().isBadRequest());
        mvc.perform(as(GARCIA_PRACTICE, "/ExplanationOfBenefit?provider=x")).andExpect(status().isBadRequest());
    }

    private void damaged(int expected, Consumer<ObjectNode> damage) throws Exception {
        ObjectNode bundle = (ObjectNode) M.readTree(real());
        damage.accept(bundle);
        served = M.writeValueAsBytes(bundle);
        mvc.perform(post("/ode/admin/seed-provider-access").header("Authorization", "Bearer " + TOKEN)).andExpect(status().is(expected));
        // the set loaded before the damage is still the one served
        mvc.perform(as(GARCIA_PRACTICE, "/ExplanationOfBenefit?patient=patient-joe-castle-payer")).andExpect(jsonPath("$.total").value(2));
        String body = mvc.perform(as(GARCIA_PRACTICE, "/ExplanationOfBenefit?patient=patient-joe-castle-payer")).andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("\"currency\""));
    }

    private static ObjectNode resource(ObjectNode bundle, String type) {
        for (JsonNode e : bundle.get("entry")) {
            if (type.equals(e.path("resource").path("resourceType").asText())) {
                return (ObjectNode) e.get("resource");
            }
        }
        throw new IllegalStateException(type);
    }

    /** Controls: each kind of bad set is refused whole, and the earlier set stays. The first is the rule that defines Provider Access. */
    @Test
    void aSetWithAnAmountOrAFinancialProfileOrNoListIsRefused() throws Exception {
        damaged(422, b -> ((ObjectNode) resource(b, "ExplanationOfBenefit").withArray("item").get(0)).withArray("adjudication").addObject()
                .putObject("amount").put("value", 62).put("currency", "USD"));
        damaged(422, b -> resource(b, "ExplanationOfBenefit").putObject("payment").putObject("amount").put("value", 1));
        damaged(422, b -> ((ObjectNode) resource(b, "ExplanationOfBenefit").get("meta")).putArray("profile")
                .add("http://hl7.org/fhir/us/carin-bb/StructureDefinition/C4BB-ExplanationOfBenefit-Oral|2.2.0"));
        damaged(422, b -> resource(b, "Group").remove("member"));
        damaged(422, b -> resource(b, "Group").remove("identifier"));
        damaged(422, b -> ((ObjectNode) resource(b, "Coverage").get("beneficiary")).put("reference", "Patient/somebody-else"));
        damaged(422, b -> resource(b, "Patient").put("resourceType", "Observation"));
        damaged(422, b -> b.put("resourceType", "Parameters"));
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("facade-test-provider-access");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

package org.ohia.facade.patientdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ohia.facade.patientdata.PatientDataFixtures.BASE;
import static org.ohia.facade.patientdata.PatientDataFixtures.TOKEN;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The read-only patient-data base: load the two real charts, then read and search them as a client would. */
@SpringBootTest
@AutoConfigureMockMvc
class PatientDataEndpointTest {

    static final Path dataDir = newTempDir();
    static final String AUTH = "Bearer " + TOKEN;
    static final String JOE = "joe-patient-joe-castle";
    static final String SARAH = "sarah-patient-sarah-okonkwo";

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PatientDataFixtures.properties(r, dataDir);
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;

    @BeforeEach
    void load() throws Exception {
        PatientDataFixtures.reset();
        mvc.perform(post("/ode/admin/seed-patient-data").header("Authorization", AUTH)).andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder search(String type, String... nameValuePairs) {
        MockHttpServletRequestBuilder b = get(BASE + "/" + type).header("Authorization", AUTH);
        for (int i = 0; i < nameValuePairs.length; i += 2) {
            b.param(nameValuePairs[i], nameValuePairs[i + 1]);
        }
        return b;
    }

    private JsonNode bundle(MockHttpServletRequestBuilder request) throws Exception {
        return mapper.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private List<String> ids(MockHttpServletRequestBuilder request) throws Exception {
        List<String> out = new ArrayList<>();
        bundle(request).path("entry").forEach(e -> out.add(e.path("resource").path("id").asText()));
        return out;
    }

    private int total(MockHttpServletRequestBuilder request) throws Exception {
        return bundle(request).get("total").asInt();
    }

    @Test
    void seedReportsWhatWasLoaded() throws Exception {
        mvc.perform(post("/ode/admin/seed-patient-data").header("Authorization", AUTH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ref").value(PatientDataFixtures.REF)).andExpect(jsonPath("$.resources").value(118))
                .andExpect(jsonPath("$.countsByType.Patient").value(2)).andExpect(jsonPath("$.countsByType.Observation").value(32))
                .andExpect(jsonPath("$.countsByType.AllergyIntolerance").value(2));
    }

    @Test
    void readsOneResourceAndRefusesWhatIsNotServed() throws Exception {
        mvc.perform(get(BASE + "/Patient/" + JOE).header("Authorization", AUTH)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", Matchers.startsWith("application/fhir+json")))
                .andExpect(jsonPath("$.name[0].family").value("Castle"));
        mvc.perform(get(BASE + "/Patient/nobody").header("Authorization", AUTH)).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/Claim/x").header("Authorization", AUTH)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.issue[0].code").value("not-supported"));
    }

    @Test
    void patientSearches() throws Exception {
        assertEquals(List.of(SARAH), ids(search("Patient", "name", "okon")));
        assertEquals(List.of(SARAH), ids(search("Patient", "family", "Okonkwo", "given", "sarah")));
        assertEquals(0, total(search("Patient", "name:exact", "okon")));
        assertEquals(List.of(JOE), ids(search("Patient", "birthdate", "2010-03-22")));
        assertEquals(List.of(SARAH), ids(search("Patient", "birthdate", "gt1990-01-01", "gender", "female")));
        assertEquals(List.of(JOE), ids(search("Patient", "birthdate", "ge2010-01-01")));
        assertEquals(List.of(SARAH), ids(search("Patient", "gender", "female")));
        assertEquals(2, total(search("Patient")));
        assertEquals(List.of(JOE), ids(search("Patient", "_id", JOE)));
        assertEquals(List.of(JOE), ids(search("Patient", "identifier", "http://texas.medicaid.gov/beneficiary|TX-MCD-0038211")));
    }

    @Test
    void aChartIsReadByPatientAndCategory() throws Exception {
        assertEquals(9, total(search("Observation", "patient", JOE, "category", "vital-signs")));
        assertEquals(8, total(search("Observation", "patient", "Patient/" + SARAH, "category", "http://terminology.hl7.org/CodeSystem/observation-category|vital-signs")));
        assertEquals(4, total(search("Observation", "patient", JOE, "category", "laboratory")));
        assertEquals(1, total(search("Observation", "patient", JOE, "code", "http://loinc.org|718-7")));
        assertEquals(1, total(search("Observation", "patient", JOE, "code", "http://loinc.org|72166-2")));
        assertEquals(2, total(search("Observation", "patient", JOE, "code", "http://loinc.org|718-7,http://loinc.org|777-3")));
        assertEquals(16, total(search("Observation", "patient", SARAH)));
    }

    @Test
    void searchesByDate() throws Exception {
        assertEquals(14, total(search("Observation", "patient", JOE, "date", "2026-05-12")));
        assertEquals(0, total(search("Observation", "patient", JOE, "date", "2026-05-13")));
        assertTrue(total(search("Observation", "patient", JOE, "date", "ge2026-05-01", "date", "le2026-05-31")) >= 14);
        assertEquals(1, total(search("Encounter", "patient", SARAH, "date", "2026-04-21")));
    }

    @Test
    void searchesTheOtherTypes() throws Exception {
        assertEquals(List.of("sarah-allergy-penicillin"), ids(search("AllergyIntolerance", "patient", SARAH)));
        assertEquals(List.of("sarah-allergy-penicillin"), ids(search("AllergyIntolerance", "patient", SARAH, "clinical-status", "active")));
        assertEquals(5, total(search("Immunization", "patient", JOE)));
        assertEquals(1, total(search("Immunization", "patient", JOE, "vaccine-code", "http://hl7.org/fhir/sid/cvx|115")));
        assertEquals(3, total(search("MedicationRequest", "patient", JOE, "intent", "order")));
        assertEquals(1, total(search("MedicationDispense", "patient", JOE)));
        assertEquals(0, total(search("Goal", "patient", JOE)));
        assertEquals(0, total(search("CareTeam", "patient", SARAH)));
        assertEquals(0, total(search("Device", "patient", SARAH)));
        assertEquals(1, total(search("DiagnosticReport", "patient", JOE, "category", "LAB")));
        assertEquals(1, total(search("Specimen", "patient", SARAH)));
        assertEquals(1, total(search("Coverage", "patient", JOE)));
        assertEquals(3, total(search("Condition", "patient", JOE)));
        assertEquals(1, total(search("Condition", "patient", JOE, "code", "http://hl7.org/fhir/sid/icd-10-cm|J45.909")));
        assertEquals(6, total(search("Procedure", "patient", JOE)));
        assertEquals(1, total(search("RelatedPerson", "patient", JOE)));
        assertTrue(total(search("Location", "address-city", "Austin")) >= 3);
        assertEquals(1, total(search("Organization", "name", "CVS")));
        assertEquals(1, total(search("ServiceRequest", "patient", SARAH)));
    }

    @Test
    void includeAndRevincludeComeBackAsIncluded() throws Exception {
        JsonNode b = bundle(search("MedicationDispense", "patient", JOE, "_include", "MedicationDispense:medication"));
        assertEquals(1, b.get("total").asInt());
        assertEquals(2, b.get("entry").size());
        assertEquals("include", b.get("entry").get(1).path("search").path("mode").asText());
        assertEquals("Medication", b.get("entry").get(1).path("resource").path("resourceType").asText());
        JsonNode p = bundle(search("Observation", "_id", "joe-vital-height", "_revinclude", "Provenance:target"));
        assertEquals("Provenance", p.get("entry").get(1).path("resource").path("resourceType").asText());
    }

    @Test
    void pagingFollowsNextAndNothingIsLost() throws Exception {
        JsonNode first = bundle(search("Observation", "patient", JOE, "_count", "5"));
        assertEquals(16, first.get("total").asInt());
        assertEquals(5, first.get("entry").size());
        String next = null;
        for (JsonNode l : first.get("link")) {
            if (l.path("relation").asText().equals("next")) {
                next = l.path("url").asText();
            }
        }
        assertTrue(next != null && next.contains("_offset=5"), "next link: " + next);
        List<String> seen = new ArrayList<>();
        for (int off = 0; off < 16; off += 5) {
            seen.addAll(ids(search("Observation", "patient", JOE, "_count", "5", "_offset", String.valueOf(off))));
        }
        assertEquals(16, seen.stream().distinct().count());
    }

    @Test
    void anUnderstoodQuestionOrAClearRefusal() throws Exception {
        mvc.perform(search("Observation", "banana", "x")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.issue[0].details.text").value(Matchers.containsString("not supported on Observation")));
        mvc.perform(search("Observation", "date", "zz2026")).andExpect(status().isBadRequest());
        mvc.perform(search("Observation", "code:text", "x")).andExpect(status().isBadRequest());
        mvc.perform(search("Observation", "_include", "Observation:patient")).andExpect(status().isBadRequest());
        mvc.perform(search("Observation", "_count", "1000")).andExpect(status().isBadRequest());
        mvc.perform(search("Observation", "_format", "xml")).andExpect(status().isBadRequest());
    }

    @Test
    void readOnlyAndGuarded() throws Exception {
        mvc.perform(get(BASE + "/Patient")).andExpect(status().isUnauthorized()).andExpect(header().string("WWW-Authenticate", "Bearer"));
        mvc.perform(get(BASE + "/Patient").header("Authorization", "Bearer wrong")).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/Patient").header("Authorization", AUTH).contentType("application/fhir+json").content("{}")).andExpect(status().isMethodNotAllowed());
        mvc.perform(put(BASE + "/Patient/" + JOE).header("Authorization", AUTH).contentType("application/fhir+json").content("{}")).andExpect(status().isMethodNotAllowed());
        mvc.perform(delete(BASE + "/Patient/" + JOE).header("Authorization", AUTH)).andExpect(status().isMethodNotAllowed());
        mvc.perform(options(BASE + "/Patient").header("Origin", "https://app.example").header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "authorization")).andExpect(status().isOk())
                .andExpect(header().exists("Access-Control-Allow-Origin"));
    }

    @Test
    void capabilityStatementIsOpenAndHonest() throws Exception {
        mvc.perform(get(BASE + "/metadata")).andExpect(status().isOk()).andExpect(jsonPath("$.resourceType").value("CapabilityStatement"))
                .andExpect(jsonPath("$.fhirVersion").value("4.0.1"))
                .andExpect(jsonPath("$.description").value(Matchers.containsString("SMART App Launch and OAuth")))
                .andExpect(jsonPath("$.rest[0].resource[?(@.type=='Observation')].searchParam[?(@.name=='category')]").exists())
                .andExpect(jsonPath("$.implementation.url").value("https://ohia.test/patient-data/fhir"));
    }

    @Test
    void aBrokenSetChangesNothing() throws Exception {
        String joe = new String(PatientDataFixtures.fixture(PatientDataFixtures.FILES.get(0)), StandardCharsets.UTF_8);
        PatientDataFixtures.overrides.put(PatientDataFixtures.FILES.get(0), joe.replace("\"reference\": \"Practitioner/joe-pract-medical\"", "\"reference\": \"Practitioner/nobody\"").getBytes(StandardCharsets.UTF_8));
        mvc.perform(post("/ode/admin/seed-patient-data").header("Authorization", AUTH)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value(Matchers.containsString("Practitioner/nobody")));
        PatientDataFixtures.reset();
        PatientDataFixtures.missing.add(PatientDataFixtures.FILES.get(1));
        mvc.perform(post("/ode/admin/seed-patient-data").header("Authorization", AUTH)).andExpect(status().is5xxServerError());
        assertEquals(2, total(search("Patient")));
    }

    @Test
    void aResourceWithoutAProfileIsRefused() throws Exception {
        String sarah = new String(PatientDataFixtures.fixture(PatientDataFixtures.FILES.get(1)), StandardCharsets.UTF_8);
        PatientDataFixtures.overrides.put(PatientDataFixtures.FILES.get(1), sarah.replaceFirst("\"profile\": \\[\\s*\"http://hl7.org/fhir/us/core/StructureDefinition/us-core-patient\"\\s*\\]", "\"profile\": []").getBytes(StandardCharsets.UTF_8));
        mvc.perform(post("/ode/admin/seed-patient-data").header("Authorization", AUTH)).andExpect(status().isUnprocessableEntity());
    }

    private static Path newTempDir() {
        try {
            return Files.createTempDirectory("patient-data-endpoint");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

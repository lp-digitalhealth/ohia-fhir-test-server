package org.ohia.facade.ehr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Loading the practice's records into a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
class EhrSeedTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static String url;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        url = EhrFixtures.configure(r, "seedtest");
    }

    @Autowired
    MockMvc mvc;
    final JdbcTemplate db = EhrFixtures.admin("seedtest");

    @BeforeEach
    void theFilesAsTheyAre() throws Exception {
        EhrFixtures.replaced.clear();
        seed().andExpect(status().isOk());
    }

    /** Other test classes read the same files, in any order. */
    @AfterAll
    static void leaveTheFilesAsTheyWere() {
        EhrFixtures.replaced.clear();
    }

    org.springframework.test.web.servlet.ResultActions seed() throws Exception {
        return mvc.perform(post("/ode/admin/seed-ehr?useCase=uc08").header("Authorization", EhrFixtures.AUTH));
    }

    static void change(String file, java.util.function.Consumer<ArrayNode> edit) throws Exception {
        ArrayNode rows = (ArrayNode) JSON.readTree(EhrFixtures.file(file));
        edit.accept(rows);
        EhrFixtures.replaced.put(file, JSON.writeValueAsBytes(rows));
    }

    @Test
    void everyValueOfEveryFileIsInItsTable() throws Exception {
        for (String table : EhrSeedService.TABLES) {
            JsonNode file = JSON.readTree(EhrFixtures.file(table + ".json"));
            assertEquals(file.size(), db.queryForObject("SELECT count(*) FROM ehr." + table, Integer.class), table);
            for (JsonNode row : file) {
                JsonNode stored = JSON.readTree(db.queryForObject("SELECT to_jsonb(t)::text FROM ehr." + table + " t WHERE id = ?", String.class, row.get("id").asText()));
                row.fields().forEachRemaining(f -> {
                    String want = f.getValue().asText();
                    String got = stored.path(f.getKey()).asText();
                    if (f.getKey().endsWith("_at")) {
                        assertEquals(OffsetDateTime.parse(want).toInstant(), OffsetDateTime.parse(got).toInstant(), table + "." + f.getKey());
                    } else {
                        assertEquals(want, got, table + "." + f.getKey());
                    }
                });
            }
        }
    }

    @Test
    void aSecondLoadChangesNothing() throws Exception {
        String versions = "SELECT string_agg(t || x, ',' ORDER BY t, i) FROM (SELECT 'p' t, id i, xmin::text x FROM ehr.patient "
                + "UNION ALL SELECT 'm', id, xmin::text FROM ehr.medication UNION ALL SELECT 'r', id, xmin::text FROM ehr.referral_order) v";
        String before = db.queryForObject(versions, String.class);
        seed().andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(0)).andExpect(jsonPath("$.ref").value("testref"))
                .andExpect(jsonPath("$.rows.problem").value(5)).andExpect(jsonPath("$.rows.medication").value(10));
        assertEquals(before, db.queryForObject(versions, String.class));
    }

    @Test
    void aChangedFileChangesItsRowsAndAnEntryThatIsGoneIsRemoved() throws Exception {
        change("medication.json", rows -> {
            rows.remove(9);
            ((ObjectNode) rows.get(0)).put("note", "at night");
        });
        seed().andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(2));
        assertEquals(9, db.queryForObject("SELECT count(*) FROM ehr.medication", Integer.class));
        assertEquals("at night", db.queryForObject("SELECT note FROM ehr.medication WHERE id = 'medication-1'", String.class));
    }

    @Test
    void aPatientWithNoEntryLeftKeepsNoOldOnes() throws Exception {
        change("patient.json", rows -> rows.add(((ObjectNode) rows.get(0).deepCopy()).put("id", "patient-2").put("patient_number", "KHC-2")));
        change("allergy.json", rows -> rows.add(((ObjectNode) rows.get(0).deepCopy()).put("id", "allergy-2").put("patient_id", "patient-2")));
        seed().andExpect(status().isOk());
        String count = "SELECT count(*) FROM ehr.allergy WHERE patient_id = 'patient-2'";
        assertEquals(1, db.queryForObject(count, Integer.class));
        EhrFixtures.replaced.remove("allergy.json");
        seed().andExpect(status().isOk());
        assertEquals(0, db.queryForObject(count, Integer.class));
        db.update("DELETE FROM ehr.patient WHERE id = 'patient-2'");
    }

    @Test
    void aBadFileChangesNothing() throws Exception {
        change("patient.json", rows -> ((ObjectNode) rows.get(0)).put("family_name", "Other"));
        change("referral_order.json", rows -> ((ObjectNode) rows.get(0)).put("refer_to_id", "nobody"));
        seed().andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.error", Matchers.startsWith("referral_order.json")));
        assertEquals("Brooks", db.queryForObject("SELECT family_name FROM ehr.patient", String.class));
        EhrFixtures.replaced.clear();
        for (var edit : List.<java.util.function.Consumer<ArrayNode>>of(
                rows -> ((ObjectNode) rows.get(0)).put("colour", "blue"),
                rows -> ((ObjectNode) rows.get(0)).remove("name"),
                rows -> ((ObjectNode) rows.get(0)).remove("id"),
                rows -> ((ObjectNode) rows.get(0)).put("onset", "last year"),
                rows -> ((ObjectNode) rows.get(1)).put("id", "problem-1"),
                ArrayNode::removeAll)) {
            EhrFixtures.replaced.clear();
            change("problem.json", edit);
            seed().andExpect(status().isUnprocessableEntity());
        }
        EhrFixtures.replaced.put("problem.json", "not json".getBytes(StandardCharsets.UTF_8));
        seed().andExpect(status().isUnprocessableEntity());
        assertEquals(5, db.queryForObject("SELECT count(*) FROM ehr.problem", Integer.class));
    }

    @Test
    void whatContradictsItselfIsRefused() throws Exception {
        for (String[] c : new String[][] {
                {"coverage", "relationship", "Child"}, {"problem", "ended", "2026-13-99", "status", "resolved"}, {"problem", "ended", "2026-11-05", "status", null},
                {"problem", "onset", "2026-12", "ended", "2026-11-05", "status", "resolved"}, {"medication", "started", "2026-02-01", "ended", "2026-01-01"},
                {"medication", "dose", "NaN"}, {"medication", "dose", "1", "dose_unit", "tablet(s) daily"}, {"allergy", "status", "resolved"},
                {"patient", "race", "White"}, {"patient", "race_code", "2106-3"}, {"patient", "race_code", "2106-3", "race", ""},
                {"problem", "ended", "2025-02-30", "status", "resolved"},
                {"patient", "race_code", "white"}, {"patient", "ethnicity_code", "2106-3"}, {"patient", "birth_sex", "female"},
                {"coverage", "insured_family_name", "Allen"},           // the patient is the insured person
                {"problem", "ended", "2026-11-05"},                     // and still active
                {"medication", "status", "taken"}, {"medication", "dose_unit", "mg"}, {"medication", "prescribed_on", "2025-02-27"},
                {"medication", "prescriber_id", "nobody"}, {"allergy", "code", "723"}, {"allergy", "reaction", "Hives"}}) {
            EhrFixtures.replaced.clear();
            change(c[0] + ".json", rows -> {
                for (int i = 1; i < c.length; i += 2) {
                    ((ObjectNode) rows.get(0)).put(c[i], c[i + 1]);
                }
            });
            assertEquals(422, seed().andReturn().getResponse().getStatus(), String.join(" ", java.util.Arrays.toString(c)));
        }
    }

    @Test
    void whatIsUnusualButTrueIsAccepted() throws Exception {
        change("medication.json", rows -> ((ObjectNode) rows.get(0)).put("dose", 2400000).put("dose_unit", "[IU]"));     // penicillin G benzathine
        change("problem.json", rows -> {
            ((ObjectNode) rows.get(0)).put("onset", "2024-02").put("ended", "2024").put("status", "resolved");
            ((ObjectNode) rows.get(1)).put("onset", "2024").put("ended", "2024-02-29").put("status", "resolved");
        });
        seed().andExpect(status().isOk());
    }

    @Test
    void aDrugComesWithItsPrescriberAndNobodyIfNoneIsNamed() throws Exception {
        String someone = JSON.readTree(EhrFixtures.file("clinician.json")).get(0).get("id").asText();
        change("medication.json", rows -> ((ObjectNode) rows.get(0)).put("prescriber_id", someone));
        seed().andExpect(status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/ode/ehr/referrals/REF-2027-008").header("Authorization", EhrFixtures.AUTH))
                .andExpect(jsonPath("$.medication[0].prescriber.npi").isNotEmpty()).andExpect(jsonPath("$.medication[1].prescriber").value(Matchers.nullValue()));
    }

    @Test
    void thePracticesUserCannotSeeHapisTables() {
        JdbcTemplate ehr = EhrFixtures.asEhr(url);
        assertEquals(1, ehr.queryForObject("SELECT count(*) FROM ehr.patient", Integer.class));
        assertThrows(DataAccessException.class, () -> ehr.queryForList("SELECT * FROM public.hfj_resource"));
        assertThrows(DataAccessException.class, () -> ehr.execute("CREATE TABLE public.extra (id int)"));
        assertEquals(1, db.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'", Integer.class));
    }

    @Test
    void theLoadNeedsTheTokenAndAKnownUseCase() throws Exception {
        mvc.perform(post("/ode/admin/seed-ehr?useCase=uc08")).andExpect(status().isUnauthorized());
        mvc.perform(post("/ode/admin/seed-ehr?useCase=uc07").header("Authorization", EhrFixtures.AUTH)).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/ode/admin/seed-ehr?data=other").header("Authorization", EhrFixtures.AUTH)).andExpect(status().isUnprocessableEntity());
    }
}

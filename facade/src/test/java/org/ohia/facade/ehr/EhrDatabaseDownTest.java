package org.ohia.facade.ehr;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Without a database, or with one that does not answer, only the practice's seat stops. */
class EhrDatabaseDownTest {

    static void rest(MockMvc mvc, String reason) throws Exception {
        mvc.perform(get("/ode/health").header("Authorization", EhrFixtures.AUTH)).andExpect(status().isOk());
        mvc.perform(post("/ode/admin/seed-ehr").header("Authorization", EhrFixtures.AUTH)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error", Matchers.containsString(reason)))
                .andExpect(jsonPath("$.error", Matchers.not(Matchers.containsString("wrong-password"))));
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    class NotConfigured {
        @DynamicPropertySource
        static void props(DynamicPropertyRegistry r) {
            EhrFixtures.configure(r, "offtest");
            r.add("facade.ehr.password", () -> "");
        }

        @Autowired
        MockMvc mvc;

        @Test
        void saysThatItIsSwitchedOff() throws Exception {
            rest(mvc, "switched off");
        }
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    class NotReachable {
        @DynamicPropertySource
        static void props(DynamicPropertyRegistry r) {
            EhrFixtures.configure(r, "downtest");
            r.add("facade.ehr.jdbc-url", () -> "jdbc:postgresql://localhost:1/none");
            r.add("facade.ehr.password", () -> "wrong-password");
        }

        @Autowired
        MockMvc mvc;

        @Test
        void saysThatItDoesNotAnswer() throws Exception {
            rest(mvc, "does not answer");
        }
    }
}

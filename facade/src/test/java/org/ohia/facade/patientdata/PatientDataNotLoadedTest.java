package org.ohia.facade.patientdata;

import static org.ohia.facade.patientdata.PatientDataFixtures.BASE;
import static org.ohia.facade.patientdata.PatientDataFixtures.TOKEN;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** A server on which nobody has loaded the charts yet: it must say so, not pretend the patient has no data. */
@SpringBootTest
@AutoConfigureMockMvc
class PatientDataNotLoadedTest {

    static final Path dataDir = newTempDir();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PatientDataFixtures.properties(r, dataDir);
    }

    @Autowired
    MockMvc mvc;

    @Test
    void readIs404AndNamesTheWayToLoad() throws Exception {
        mvc.perform(get(BASE + "/Patient/x").header("Authorization", "Bearer " + TOKEN)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.issue[0].details.text").value(Matchers.containsString("seed-patient-data")));
    }

    @Test
    void searchIsAnEmptyBundleThatSaysNothingIsLoaded() throws Exception {
        mvc.perform(get(BASE + "/Observation").param("patient", "x").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.entry.length()").value(1))
                .andExpect(jsonPath("$.entry[0].search.mode").value("outcome"));
    }

    private static Path newTempDir() {
        try {
            return Files.createTempDirectory("patient-data-empty");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

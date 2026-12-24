package org.ohia.facade.ehr;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Worklist, preview and push, against a stand-in bridge. facade/e2e runs the same against the real one. */
@SpringBootTest
@AutoConfigureMockMvc
class EhrPushTest {

    static final String BRIDGE_TOKEN = "the-bridge-token";
    static final String PUSH = "/ode/ehr/referrals/REF-2027-008/push";
    static HttpServer bridge;
    static String base;
    static volatile int answerStatus;
    static volatile String answer;
    static volatile int calls;
    static volatile String path;
    static volatile String authorization;
    static volatile String contentType;
    static volatile byte[] received;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws Exception {
        EhrFixtures.configure(r, "pushtest");
        bridge = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        bridge.createContext("/", ex -> {
            calls++;
            path = ex.getRequestURI().getPath();
            authorization = ex.getRequestHeaders().getFirst("Authorization");
            contentType = ex.getRequestHeaders().getFirst("Content-Type");
            received = ex.getRequestBody().readAllBytes();
            byte[] b = answer.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(answerStatus, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        bridge.start();
        base = "http://127.0.0.1:" + bridge.getAddress().getPort();
        Path clients = Files.createTempFile("ehr-clients", ".json");
        Files.writeString(clients, "{\"clients\":[" + client("ode-360x-bridge", base + "/360x/inbound") + "," + client("other", base + "/other") + "," + client("gone", "http://127.0.0.1:1") + "]}");
        r.add("facade.clients-file", clients::toString);
        r.add("facade.send.allow-http", () -> "true");
        r.add("facade.send.allow-private-targets", () -> "true");
        r.add("facade.ehr.bridge.url", () -> base + "/360x/inbound");
        r.add("facade.ehr.bridge.token", () -> BRIDGE_TOKEN);
    }

    static String client(String id, String prefix) {
        return "{\"clientId\":\"" + id + "\",\"requestingOrganization\":\"Organization/x\",\"allowedTargetPrefixes\":[\"" + prefix + "\"],\"jwks\":{\"keys\":[]}}";
    }

    @Autowired
    MockMvc mvc;
    final JdbcTemplate db = EhrFixtures.admin("pushtest");

    @BeforeEach
    void loadedAndNothingSent() throws Exception {
        EhrFixtures.replaced.clear();
        call(post("/ode/admin/seed-ehr")).andExpect(status().isOk());
        db.update("DELETE FROM ehr.outbound_message");
        calls = 0;
        answerStatus = 200;
        answer = "{\"referral_id\":\"REF-2027-008\",\"file\":\"REF-2027-008.json\",\"loss_notes\":[\"one\"],\"bundle\":{\"secret\":1},\"ode_response\":{}}";
    }

    ResultActions call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b.header("Authorization", EhrFixtures.AUTH));
    }

    ResultActions push(String body) throws Exception {
        return call(post(PUSH).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void theWorklistAndTheRecordComeFromTheTables() throws Exception {
        call(get("/ode/ehr/referrals")).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value("REF-2027-008"))
                .andExpect(jsonPath("$[0].patient").value("Angela Brooks")).andExpect(jsonPath("$[0].last_push").value(Matchers.nullValue()));
        call(get("/ode/ehr/referrals/REF-2027-008")).andExpect(jsonPath("$.practice.name").value("The Kidney and Hypertension Center"))
                .andExpect(jsonPath("$.problem.length()").value(Matchers.greaterThan(1))).andExpect(jsonPath("$.medication[0].position").value(1));
        call(get("/ode/ehr/referrals/none")).andExpect(status().isNotFound());
        mvc.perform(get("/ode/ehr/referrals")).andExpect(status().isUnauthorized());
        mvc.perform(post(PUSH)).andExpect(status().isUnauthorized());
    }

    @Test
    void theRecordReadFromTheTablesGivesTheSameMessageAsTheFiles() throws Exception {
        EhrRecords records = context.getBean(EhrRecords.class);
        var fromTables = ReferralRequest360x.build(records.referral("REF-2027-008").orElseThrow(), ReferralRequest360xTest.ZONE, ReferralRequest360xTest.NOW);
        assertEquals(ReferralRequest360xTest.withoutIds(ReferralRequest360xTest.utf8(ReferralRequest360xTest.reference("message.hl7"))),
                ReferralRequest360xTest.withoutIds(fromTables.hl7v2()));
        assertEquals(ReferralRequest360xTest.withoutIds(ReferralRequest360xTest.utf8(ReferralRequest360xTest.reference("document.xml"))),
                ReferralRequest360xTest.withoutIds(fromTables.document()));
    }

    @Autowired
    org.springframework.context.ApplicationContext context;

    @Test
    void aPreviewSendsAndRecordsNothing() throws Exception {
        call(post("/ode/ehr/referrals/REF-2027-008/preview")).andExpect(status().isOk()).andExpect(jsonPath("$.hl7v2", Matchers.startsWith("MSH|")))
                .andExpect(jsonPath("$.document", Matchers.containsString("<ClinicalDocument")));
        assertEquals(0, calls);
        assertEquals(0, db.queryForObject("SELECT count(*) FROM ehr.outbound_message", Integer.class));
        call(post("/ode/ehr/referrals/none/preview")).andExpect(status().is4xxClientError());
    }

    @Test
    void aPushSendsThePackageSignsInAndRecordsTheAnswer() throws Exception {
        String shown = push("{}").andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("delivered")).andExpect(jsonPath("$.http_status").value(200))
                .andExpect(jsonPath("$.answer.file").value("REF-2027-008.json")).andExpect(jsonPath("$.answer.loss_notes[0]").value("one"))
                .andExpect(jsonPath("$.answer.bundle").doesNotExist()).andExpect(jsonPath("$.package").doesNotExist()).andReturn().getResponse().getContentAsString();
        assertEquals("/360x/inbound", path);
        assertEquals("Bearer " + BRIDGE_TOKEN, authorization);
        assertEquals("application/zip", contentType);
        assertArrayEquals(db.queryForObject("SELECT package FROM ehr.outbound_message", byte[].class), received);
        assertTrue(ReferralRequest360xTest.unzip(received).containsKey("IHE_XDM/SUBSET01/METADATA.XML"));
        assertFalse(shown.contains(BRIDGE_TOKEN));
        assertFalse(db.queryForObject("SELECT (to_jsonb(m) - 'package')::text FROM ehr.outbound_message m", String.class).contains(BRIDGE_TOKEN));
        call(get("/ode/ehr/referrals/REF-2027-008/messages")).andExpect(jsonPath("$.length()").value(1));
        call(get("/ode/ehr/referrals")).andExpect(jsonPath("$[0].last_push.outcome").value("delivered"));
        call(get("/ode/ehr/bridge")).andExpect(jsonPath("$.registered").value(true)).andExpect(jsonPath("$.tokenSet").value(true)).andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void theServersOwnTokenGoesOnlyToItsOwnBridge() throws Exception {
        push("{\"clientId\":\"other\",\"targetUrl\":\"" + base + "/other\"}").andExpect(jsonPath("$.outcome").value("delivered"));
        assertNull(authorization);
        push("{\"clientId\":\"ode-360x-bridge\",\"targetUrl\":\"" + base + "/360x/inbound/else\"}").andExpect(jsonPath("$.outcome").value("delivered"));
        assertNull(authorization);
        push("{\"clientId\":\"other\",\"targetUrl\":\"" + base + "/other\",\"bearerToken\":\"theirs-for-once\"}").andExpect(jsonPath("$.outcome").value("delivered"));
        assertEquals("Bearer theirs-for-once", authorization);
        assertEquals(0, db.queryForObject("SELECT count(*) FROM ehr.outbound_message m WHERE (to_jsonb(m) - 'package')::text LIKE '%theirs-for-once%'", Integer.class));
    }

    @Test
    void anAddressThatIsNotRegisteredIsRefusedAndNothingIsRecorded() throws Exception {
        push("{\"clientId\":\"other\",\"targetUrl\":\"" + base + "/360x/inbound\"}").andExpect(status().isForbidden());
        push("{\"clientId\":\"nobody\",\"targetUrl\":\"" + base + "/other\"}").andExpect(status().is4xxClientError());
        push("{\"targetUrl\":\"" + base + "/other\"}").andExpect(status().is4xxClientError());
        assertEquals(0, calls);
        assertEquals(0, db.queryForObject("SELECT count(*) FROM ehr.outbound_message", Integer.class));
    }

    @Test
    void aRefusalAndASilentBridgeAreRecorded() throws Exception {
        answerStatus = 422;
        answer = "{\"detail\":\"not a package\"}";
        push("{}").andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("rejected-by-target")).andExpect(jsonPath("$.answer.detail").value("not a package"));
        answerStatus = 502;
        answer = "<html>\0" + "x".repeat(5000);
        push("{}").andExpect(jsonPath("$.outcome").value("rejected-by-target")).andExpect(jsonPath("$.answer", Matchers.hasLength(2003)));
        push("{\"clientId\":\"gone\",\"targetUrl\":\"http://127.0.0.1:1/x\"}").andExpect(jsonPath("$.outcome").value("unreachable")).andExpect(jsonPath("$.error", Matchers.notNullValue()));
        call(get("/ode/ehr/referrals/REF-2027-008/messages")).andExpect(jsonPath("$.length()").value(3)).andExpect(jsonPath("$[0].outcome").value("unreachable"));
    }

    @Test
    void aTokenThatNoHeaderCanCarryIsRefusedAndNeverRepeated() throws Exception {
        String said = push("{\"clientId\":\"other\",\"targetUrl\":\"" + base + "/other\",\"bearerToken\":\"SECRET-A\\nSECRET-B\"}").andExpect(status().isUnprocessableEntity())
                .andReturn().getResponse().getContentAsString();
        assertFalse(said.contains("SECRET"), said);
        assertEquals(0, calls);
        assertEquals(0, db.queryForObject("SELECT count(*) FROM ehr.outbound_message", Integer.class));
    }

    @Test
    void aTokenThatTheBridgeSendsBackIsNotStored() throws Exception {
        answer = "{\"detail\":\"you sent Bearer " + BRIDGE_TOKEN + "\"}";
        push("{}").andExpect(jsonPath("$.answer.detail").value("you sent Bearer [token]"));
    }

    /** The connection is cut inside a transaction, as when the database stops. */
    @Test
    void aDatabaseThatIsLostDuringTheWorkIsSaidPlainly() {
        EhrDatabase database = context.getBean(EhrDatabase.class);
        assertThrows(org.ohia.facade.common.EhrUnavailableException.class, () -> database.inTransaction(j ->
                db.queryForObject("SELECT pg_terminate_backend(" + j.queryForObject("SELECT pg_backend_pid()", Integer.class) + ")", Boolean.class)));
    }

    /** Loading the records again must not remove what was sent. */
    @Test
    void loadingAgainKeepsWhatWasSent() throws Exception {
        push("{}").andExpect(jsonPath("$.outcome").value("delivered"));
        call(post("/ode/admin/seed-ehr")).andExpect(status().isOk());
        assertEquals(1, db.queryForObject("SELECT count(*) FROM ehr.outbound_message", Integer.class));
    }
}

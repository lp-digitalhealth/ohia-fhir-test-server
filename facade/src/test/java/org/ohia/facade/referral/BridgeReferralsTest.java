package org.ohia.facade.referral;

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
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ohia.facade.config.BridgeProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** The dentist's side of a referral that came through the bridge. CI runs the same with the real bridge and the real HAPI. */
@SpringBootTest
@AutoConfigureMockMvc
class BridgeReferralsTest {

    static final ObjectMapper M = new ObjectMapper();
    static final String ALL = "/ode/bridge/referrals";
    static HttpServer server;
    static ObjectNode episode;
    static ObjectNode task;
    static List<String> calls = new ArrayList<>();
    static List<String> bearers = new ArrayList<>();
    static String lastEvent;
    static String lastQuery;
    static int eventStatus;
    static int patchStatus;
    static boolean bridgeKeepsSilent;
    static Runnable beforePatch;

    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", BridgeReferralsTest::serve);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        r.add("facade.hapi-base-url", () -> base + "/fhir");
        r.add("facade.bridge.url", () -> base + "/");
        r.add("facade.bridge.token", () -> "the-bridge-token");
        r.add("facade.api-token", () -> "test-token");
        String data = Files.createTempDirectory("bridge-referrals").toString();
        r.add("facade.data-dir", () -> data);
    }

    @BeforeEach
    void fresh() throws Exception {
        calls.clear();
        bearers.clear();
        lastEvent = lastQuery = null;
        eventStatus = patchStatus = 200;
        bridgeKeepsSilent = false;
        beforePatch = () -> { };
        episode = (ObjectNode) M.readTree("{'referral_id':'REF-1','task_id':'Task/77','initiated_by':'medical','status':'requested','accepted':false,'cancellation':null,'created':'2027-01-02T10:00:00+00:00','context':{'patient':'SECRET PID'}}".replace('\'', '"'));
        task = (ObjectNode) M.readTree(("{'resourceType':'Task','id':'77','meta':{'versionId':'3'},'status':'requested','identifier':[{'system':'urn:ohia:referral-id','value':'REF-1'},{'system':'urn:oid:2.999.1','value':'REF-1'}],"
                + "'businessStatus':{'text':'Referral Sent'},'focus':{'reference':'ServiceRequest/8'},'for':{'reference':'Patient/2'},'note':[{'authorString':'360X bridge','text':'How the bridge read it'}]}").replace('\'', '"'));
    }

    static String others() {
        return ("{'resourceType':'ServiceRequest','id':'8','code':{'text':'Oral evaluation'},'occurrencePeriod':{'end':'2027-02-16'},'subject':{'reference':'Patient/2'},'requester':{'reference':'PractitionerRole/5'},'replaces':[{'reference':'ServiceRequest/1'}],'reasonReference':[{'reference':'Condition/10'}]};"
                + "{'resourceType':'Patient','id':'2','name':[{'use':'old','given':['Angela'],'family':'Miller'},{'given':['Ann'],'family':'Ended','period':{'end':'2010'}},{'given':['Ann'],'family':'Later','period':{'start':'2999-01'}},{'use':'anonymous','family':'Doe'},{'given':['Angela'],'family':'Brooks','period':{'start':'2010'}}]};{'resourceType':'PractitionerRole','id':'5','practitioner':{'reference':'Practitioner/6'},'organization':{'reference':'Organization/4'}};"
                + "{'resourceType':'Practitioner','id':'6','name':[{'prefix':['Dr.'],'given':['Helen'],'family':'Voss'}]};{'resourceType':'Organization','id':'4','name':'Kidney Center'};{'resourceType':'Condition','id':'10','code':{'text':'Mine'}};"
                + "{'resourceType':'Task','id':'70','status':'cancelled','focus':{'reference':'ServiceRequest/1'}};{'resourceType':'ServiceRequest','id':'1','reasonReference':[{'reference':'Condition/11'}]};{'resourceType':'Condition','id':'11','code':{'text':'Of the replaced one'}}").replace('\'', '"');
    }

    static synchronized void serve(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath().replaceFirst("^//", "/");
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        calls.add(ex.getRequestMethod() + " " + path);
        int code = 200;
        String out;
        if (!path.startsWith("/fhir")) {
            bearers.add(ex.getRequestHeaders().getFirst("Authorization"));
        }
        if (path.equals("/episodes")) {
            ObjectNode dental = episode.deepCopy().put("initiated_by", "dental").put("task_id", "Task/99");
            out = M.createObjectNode().set("episodes", M.createArrayNode().add(episode).add(dental).add(episode.deepCopy().putNull("task_id"))).toString();
        } else if (path.equals("/episodes/REF-1/inbox")) {
            out = "{\"resources\":[" + task + "," + others().replace(";", ",") + "]}";
        } else if (path.equals("/ode/task-event")) {
            lastEvent = body;
            code = eventStatus;
            if (code == 200 && !bridgeKeepsSilent) {
                episode.put("accepted", true).put("status", "accepted");
            }
            out = code == 200 ? "{\"event\":\"accept\"}" : "{\"detail\":\"the bridge says why\"}";
        } else if (ex.getRequestMethod().equals("PATCH")) {
            beforePatch.run();
            code = patchStatus;
            if (code == 200 && !("W/\"" + task.path("meta").path("versionId").asText() + "\"").equals(ex.getRequestHeaders().getFirst("If-Match"))) {
                code = 412;
            }
            if (code == 200) {
                for (JsonNode op : M.readTree(body)) {
                    task.set(op.path("path").asText().substring(1), op.path("value"));
                }
            }
            out = "{}";
        } else if (path.equals("/fhir/Task/77")) {
            out = task.toString();
        } else if (path.equals("/fhir/Task")) {
            lastQuery = ex.getRequestURI().getQuery() + " " + ex.getRequestHeaders().getFirst("Cache-Control");
            StringBuilder b = new StringBuilder("{\"entry\":[{\"resource\":" + task + "}");
            for (String r : others().split(";")) {
                b.append(",{\"resource\":").append(r).append("}");
            }
            out = b + "]}";
        } else {
            code = 404;
            out = "{}";
        }
        byte[] b = out.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(code, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    ResultActions read(String path) throws Exception {
        return mvc.perform(get(path).header("Authorization", "Bearer test-token"));
    }

    ResultActions accept() throws Exception {
        return mvc.perform(post(ALL + "/77/accept").header("Authorization", "Bearer test-token"));
    }

    @Test
    void theWorklistShowsWhatTheBridgeStoredForMedicalPractices() throws Exception {
        String shown = read(ALL).andExpect(status().isOk())
                .andExpect(jsonPath("$.referrals.length()").value(1))
                .andExpect(jsonPath("$.referrals[0].patient").value("Angela Brooks"))
                .andExpect(jsonPath("$.referrals[0].from").value("Dr. Helen Voss, Kidney Center"))
                .andExpect(jsonPath("$.referrals[0].service").value("Oral evaluation"))
                .andExpect(jsonPath("$.referrals[0].seenBy").value("2027-02-16"))
                .andExpect(jsonPath("$.referrals[0].step").value("Referral Sent"))
                .andExpect(jsonPath("$.referrals[0].canAccept").value(true))
                .andReturn().getResponse().getContentAsString();
        assertFalse(shown.contains("SECRET"), shown);          // nothing of the bridge's own record but what is listed
        assertTrue(lastQuery.startsWith("_id=77&") && lastQuery.endsWith("no-cache"), lastQuery);
        assertTrue(bearers.stream().allMatch("Bearer the-bridge-token"::equals), bearers.toString());
    }

    @Test
    void anOpenedReferralHoldsNothingOfTheOneThatItReplaced() throws Exception {
        read(ALL + "/77").andExpect(status().isOk())
                .andExpect(jsonPath("$.bundle.entry[?(@.resource.resourceType=='Condition')].resource.code.text").value(Matchers.contains("Mine")))
                .andExpect(jsonPath("$.bundle.entry[?(@.resource.resourceType=='Task')].resource.id").value(Matchers.contains("77")))
                .andExpect(jsonPath("$.bundle.entry[?(@.resource.resourceType=='Organization')].resource.name").value(Matchers.contains("Kidney Center")));
        for (String unknown : List.of("70", "99", "no-such")) {
            read(ALL + "/" + unknown).andExpect(status().isNotFound());
        }
    }

    @Test
    void acceptingTellsTheBridgeFirstAndThenChangesTheTask() throws Exception {
        accept().andExpect(status().isOk()).andExpect(jsonPath("$.status").value("accepted"));
        assertEquals("accepted", task.path("status").asText());
        assertEquals("accepted", task.path("businessStatus").path("coding").path(0).path("code").asText());
        assertEquals("Accepted", task.path("businessStatus").path("text").asText());
        assertTrue(calls.indexOf("POST /ode/task-event") < calls.indexOf("PATCH /fhir/Task/77") && calls.contains("POST /ode/task-event"), calls.toString());
        JsonNode event = M.readTree(lastEvent).path("task");
        assertEquals("urn:oid:2.999.1", event.path("identifier").path(1).path("system").asText());       // whose number it is
        assertTrue(event.path("note").isMissingNode());                       // the bridge's own notes are not the dentist's words
        // once more: nothing is sent, and nothing changes
        calls.clear();
        accept().andExpect(status().isConflict()).andExpect(jsonPath("$.error").value(Matchers.containsString("already accepted")));
        assertFalse(calls.contains("POST /ode/task-event") || calls.contains("PATCH /fhir/Task/77"), calls.toString());
        read(ALL).andExpect(jsonPath("$.referrals[0].canAccept").value(false)).andExpect(jsonPath("$.referrals[0].step").value("Accepted"));
        episode.put("cancellation", "requested");              // the dentist has to see it
        read(ALL).andExpect(jsonPath("$.referrals[0].canAccept").value(false)).andExpect(jsonPath("$.referrals[0].note").value(Matchers.containsString("asked to cancel")));
    }

    @Test
    void ifTheBridgeRefusesNothingChanges() throws Exception {
        eventStatus = 422;
        accept().andExpect(status().isBadGateway()).andExpect(jsonPath("$.error").value(Matchers.containsString("the bridge says why")));
        assertEquals("requested", task.path("status").asText());
        eventStatus = 200;
        bridgeKeepsSilent = true;             // it answers 200 also when it had nothing to send
        accept().andExpect(status().isConflict());
        assertEquals("requested", task.path("status").asText());
        assertFalse(calls.contains("PATCH /fhir/Task/77"), calls.toString());
    }

    @Test
    void afterAFailureHalfWayOnlyTheRestIsDone() throws Exception {
        patchStatus = 500;
        accept().andExpect(status().isBadGateway());
        assertEquals("requested", task.path("status").asText());
        read(ALL).andExpect(jsonPath("$.referrals[0].canAccept").value(true));
        patchStatus = 200;
        calls.clear();
        accept().andExpect(status().isOk());
        assertEquals("accepted", task.path("status").asText());
        assertFalse(calls.contains("POST /ode/task-event"), calls.toString());       // the doctor gets one answer, not two
        // the same when the doctor, who has the answer, asks to cancel before it is repaired
        task.put("status", "requested");
        episode.put("cancellation", "requested");
        accept().andExpect(status().isOk());
        assertEquals("accepted", task.path("status").asText());
        for (String closed : List.of("closing", "confirmed")) {
            task.put("status", "requested");
            episode.put("cancellation", closed);
            accept().andExpect(status().isConflict());
        }
    }

    @Test
    void aChangeAtTheSameMomentIsNotOverwritten() throws Exception {
        beforePatch = () -> {
            task.put("status", "cancelled");
            ((ObjectNode) task.path("meta")).put("versionId", "4");
        };
        accept().andExpect(status().isConflict());
        assertEquals("cancelled", task.path("status").asText());
    }

    @Test
    void twoAtOnceBothSucceed() throws Exception {
        beforePatch = () -> {
            task.put("status", "accepted");
            ((ObjectNode) task.path("meta")).put("versionId", "4");
        };
        accept().andExpect(status().isOk());
    }

    @Test
    void whatIsCancelledOrClosedCanNotBeAccepted() throws Exception {
        episode.put("cancellation", "requested");
        accept().andExpect(status().isConflict()).andExpect(jsonPath("$.error").value(Matchers.containsString("asked to cancel")));
        episode.putNull("cancellation").put("status", "rejected");
        task.put("status", "rejected");
        accept().andExpect(status().isConflict()).andExpect(jsonPath("$.error").value(Matchers.containsString("it is rejected")));
        assertFalse(calls.contains("POST /ode/task-event"), calls.toString());
    }

    @Test
    void onlyWithTheSharedToken() throws Exception {
        mvc.perform(get(ALL)).andExpect(status().isUnauthorized());
        mvc.perform(post(ALL + "/77/accept")).andExpect(status().isUnauthorized());
        assertTrue(calls.isEmpty());
    }

    @Test
    void aServerWithoutABridgeListsNothing() {
        for (BridgeProperties off : List.of(new BridgeProperties("", "t"), new BridgeProperties("http://bridge:8000", ""))) {
            BridgeReferrals none = new BridgeReferrals(new BridgeClient(off, M), null, M, null);
            assertEquals(List.of(), none.list().get("referrals"));
            assertTrue(none.open("77").isEmpty() && none.accept("77").isEmpty());
        }
        assertFalse(new BridgeProperties("u", "secret").toString().contains("secret"));
    }
}

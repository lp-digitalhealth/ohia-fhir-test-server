package org.ohia.facade.referral;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.ohia.facade.common.ConflictException;
import org.ohia.facade.common.UpstreamException;
import org.ohia.facade.hapi.HapiClient;
import org.springframework.stereotype.Service;

/**
 * The dentist's side of a referral that came through the 360X bridge. The bridge stored it on HAPI and keeps a record of it.
 * To accept it takes two steps in two places: the bridge makes the answer for the sender, and the referral's Task on HAPI
 * becomes "accepted" (the bridge leaves that to the dental system). The answer comes first: if the bridge refuses, nothing
 * has changed. If the second step fails, accepting again does only what is left.
 */
@Service
public class BridgeReferrals {

    private static final int NEWEST = 30;
    private static final Set<String> TO_ACCEPT = Set.of("requested", "received");
    private static final String STATUS_SYSTEM = "http://hl7.org/fhir/us/ode/CodeSystem/ode-referral-sub-status";
    private static final String WITH = "&_include=Task:focus&_include=Task:subject&_include:iterate=ServiceRequest:requester"
            + "&_include:iterate=PractitionerRole:practitioner&_include:iterate=PractitionerRole:organization";

    private final BridgeClient bridge;
    private final HapiClient hapi;
    private final ObjectMapper mapper;
    private final Clock clock;

    public BridgeReferrals(BridgeClient bridge, HapiClient hapi, ObjectMapper mapper, Clock clock) {
        this.bridge = bridge;
        this.hapi = hapi;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** The newest referrals of medical practices, as the worklist shows them. */
    public Map<String, Object> list() {
        if (!bridge.configured()) {
            return Map.of("on", false, "referrals", List.of());
        }
        List<JsonNode> records = records().stream().sorted(Comparator.comparing((JsonNode e) -> e.path("created").asText()).reversed()).limit(NEWEST).toList();
        List<Map<String, Object>> out = new ArrayList<>();
        if (!records.isEmpty()) {
            String ids = String.join(",", records.stream().map(BridgeReferrals::taskId).toList());
            Map<String, JsonNode> found = new HashMap<>();
            for (JsonNode e : parse(hapi.search("Task?_id=" + ids + "&_count=" + NEWEST + WITH)).path("entry")) {
                JsonNode r = e.path("resource");
                found.put(r.path("resourceType").asText() + "/" + r.path("id").asText(), r);
            }
            for (JsonNode e : records) {
                JsonNode task = found.get("Task/" + taskId(e));
                if (task != null) {          // else HAPI was cleared, or the record is of another server
                    out.add(row(e, task, found));
                }
            }
        }
        return Map.of("on", true, "referrals", out);
    }

    /** One referral: its row, and its resources as a Bundle that the page's record view reads. */
    public Optional<Map<String, Object>> open(String taskId) {
        Optional<JsonNode> held = record(taskId);
        if (held.isEmpty()) {
            return Optional.empty();
        }
        ObjectNode bundle = mapper.createObjectNode().put("resourceType", "Bundle").put("type", "collection");
        ArrayNode entries = bundle.putArray("entry");
        Map<String, JsonNode> found = new LinkedHashMap<>();
        for (JsonNode r : bridge.inbox(held.get().path("referral_id").asText()).path("resources")) {
            found.put(r.path("resourceType").asText() + "/" + r.path("id").asText(), r);
        }
        JsonNode task = found.get("Task/" + taskId);
        if (task == null) {
            return Optional.empty();
        }
        // Only what this Task leads to: with the same number there can also be the referral that it replaced.
        Map<String, JsonNode> own = new LinkedHashMap<>();
        follow(task, "Task/" + taskId, found, own);
        own.values().forEach(r -> entries.addObject().set("resource", r));
        return Optional.of(Map.of("referral", row(held.get(), task, found), "bundle", bundle));
    }

    private static void follow(JsonNode resource, String key, Map<String, JsonNode> found, Map<String, JsonNode> own) {
        if (own.putIfAbsent(key, resource) != null) {
            return;
        }
        boolean task = key.startsWith("Task/");
        for (String next : resource.findValuesAsText("reference")) {
            // One Task leads to one request. Any other, such as the one that this request replaces, is another referral.
            boolean another = next.startsWith("Task/") || next.startsWith("ServiceRequest/") && !(task && next.equals(resource.path("focus").path("reference").asText()));
            if (!another && found.containsKey(next)) {
                follow(found.get(next), next, found, own);
            }
        }
    }

    /** Empty: the bridge has no such referral. */
    public Optional<Map<String, Object>> accept(String taskId) {
        Optional<JsonNode> held = record(taskId);
        Optional<JsonNode> stored = held.isEmpty() ? Optional.empty() : hapi.read("Task", taskId).map(this::parse);
        if (stored.isEmpty()) {
            return Optional.empty();
        }
        JsonNode task = stored.get();
        String why = whyNot(held.get(), task);
        if (why != null) {
            throw new ConflictException(why);
        }
        boolean told = held.get().path("accepted").asBoolean();
        if (!told) {
            ObjectNode event = mapper.createObjectNode().put("resourceType", "Task").put("id", taskId).put("status", "accepted");
            event.set("identifier", task.path("identifier"));      // the number, and who gave it
            bridge.taskEvent(event);
            // It answers also when it sent nothing. What its record says now is what counts.
            if (!record(taskId).map(e -> e.path("accepted").asBoolean()).orElse(false)) {
                throw new ConflictException("The bridge did not accept this referral. Open it again to see its state.");
            }
        }
        if (TO_ACCEPT.contains(task.path("status").asText()) && !hapi.patch("Task", taskId, accepted(), task.path("meta").path("versionId").asText())
                && !"accepted".equals(hapi.read("Task", taskId).map(this::parse).map(t -> t.path("status").asText()).orElse(""))) {
            throw new ConflictException("The referral was changed by someone else at the same moment. Open it again to see its state.");
        }
        return Optional.of(Map.of("taskId", taskId, "number", held.get().path("referral_id").asText(), "status", "accepted"));
    }

    private String accepted() {
        ArrayNode ops = mapper.createArrayNode();
        ops.addObject().put("op", "add").put("path", "/status").put("value", "accepted");
        ObjectNode state = mapper.createObjectNode().put("text", "Accepted");
        state.putArray("coding").addObject().put("system", STATUS_SYSTEM).put("code", "accepted").put("display", "Accepted");
        ops.addObject().put("op", "add").put("path", "/businessStatus").set("value", state);
        ops.addObject().put("op", "add").put("path", "/lastModified").put("value", Instant.now(clock).truncatedTo(ChronoUnit.SECONDS).toString());
        return ops.toString();
    }

    /** Why this referral can not be accepted now; null: it can. */
    private static String whyNot(JsonNode held, JsonNode task) {
        String status = task.path("status").asText();
        boolean told = held.path("accepted").asBoolean();
        if (told && "accepted".equals(status)) {
            return held.path("cancellation").asText("").isEmpty() ? "This referral is already accepted. The answer for the doctor is made."
                    : "You accepted this referral. Since then the practice asked to cancel it. It can not be answered on this page yet.";
        }
        if (told && TO_ACCEPT.contains(status) && !Set.of("closing", "confirmed").contains(held.path("cancellation").asText(""))) {
            return null;          // the doctor was told, and only the Task is left: also if the practice asked to cancel since
        }
        if (!held.path("cancellation").asText("").isEmpty()) {          // JSON null reads as ""
            return "The practice asked to cancel this referral.";
        }
        if (TO_ACCEPT.contains(status) && "requested".equals(held.path("status").asText()) || !told && "accepted".equals(status)) {
            return null;
        }
        return "This referral can not be accepted any more: it is " + status + ".";
    }

    private Map<String, Object> row(JsonNode held, JsonNode task, Map<String, JsonNode> found) {
        JsonNode request = at(found, task.path("focus"));
        JsonNode patient = at(found, task.path("for"));
        JsonNode role = at(found, request.path("requester"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("taskId", taskId(held));
        m.put("number", held.path("referral_id").asText());
        m.put("receivedAt", held.path("created").asText());
        m.put("patient", name(patient));
        m.put("service", request.path("code").path("text").asText());
        m.put("seenBy", request.path("occurrencePeriod").path("end").asText());
        m.put("from", String.join(", ", List.of(name(at(found, role.path("practitioner"))), at(found, role.path("organization")).path("name").asText()).stream().filter(s -> !s.isEmpty()).toList()));
        m.put("status", task.path("status").asText());
        m.put("step", task.path("businessStatus").path("text").asText(task.path("businessStatus").path("coding").path(0).path("display").asText()));
        String why = whyNot(held, task);
        m.put("canAccept", why == null);
        m.put("note", why == null ? "" : why);
        return m;
    }

    private List<JsonNode> records() {
        List<JsonNode> mine = new ArrayList<>();
        for (JsonNode e : bridge.episodes()) {
            if ("medical".equals(e.path("initiated_by").asText()) && taskId(e).matches("[A-Za-z0-9\\-.]{1,64}")) {
                mine.add(e);
            }
        }
        return mine;
    }

    private Optional<JsonNode> record(String taskId) {
        return bridge.configured() ? records().stream().filter(e -> taskId(e).equals(taskId)).findFirst() : Optional.empty();
    }

    private static String taskId(JsonNode held) {
        return held.path("task_id").isTextual() ? end(held.path("task_id").asText()) : "";
    }

    private static String end(String reference) {
        return reference.substring(reference.lastIndexOf('/') + 1);
    }

    private JsonNode at(Map<String, JsonNode> found, JsonNode reference) {
        return found.getOrDefault(reference.path("reference").asText(), mapper.missingNode());
    }

    /** Of several names, the one that is good today: viewer.js has the same rule (current), so that the list and the record agree. */
    private JsonNode current(JsonNode names) {
        String today = LocalDate.now(clock).toString();
        List<JsonNode> good = new ArrayList<>();
        for (JsonNode n : names) {
            String start = day(n.path("period").path("start"));
            String end = day(n.path("period").path("end"));
            if (!Set.of("old", "maiden").contains(n.path("use").asText()) && (end.isEmpty() || end.compareTo(today.substring(0, end.length())) >= 0)
                    && start.compareTo(today.substring(0, start.length())) <= 0) {
                good.add(n);
            }
        }
        return good.stream().filter(n -> !Set.of("temp", "anonymous", "nickname").contains(n.path("use").asText())).findFirst()
                .orElse(good.isEmpty() ? names.path(0) : good.get(0));
    }

    private static String day(JsonNode time) {
        String said = time.asText();
        return said.substring(0, Math.min(10, said.length()));
    }

    private String name(JsonNode person) {
        JsonNode n = current(person.path("name"));
        List<String> words = new ArrayList<>();
        n.path("prefix").forEach(p -> words.add(p.asText()));
        n.path("given").forEach(g -> words.add(g.asText()));
        words.add(n.path("family").asText());
        String all = String.join(" ", words).trim();
        return all.isEmpty() ? n.path("text").asText() : all;
    }

    private JsonNode parse(String json) {
        try {
            return mapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new UpstreamException("HAPI's answer is not JSON", e);
        }
    }
}

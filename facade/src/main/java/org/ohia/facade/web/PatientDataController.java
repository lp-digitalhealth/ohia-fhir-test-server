package org.ohia.facade.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import org.ohia.facade.config.FacadeProperties;
import org.ohia.facade.patientdata.PatientDataSearch;
import org.ohia.facade.patientdata.PatientDataSeedService;
import org.ohia.facade.patientdata.PatientDataStore;
import org.ohia.facade.seed.DataVersion;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The read-only patient-data FHIR base: {@code /patient-data/fhir}. It serves two complete US Core 6.1.0 patient charts
 * (the ONC (g)(10) "patient data" side) so a client can read and search a chart: Patient, Condition, Observation,
 * MedicationRequest, Immunization and the rest. Reads and searches only: a write is refused (405) and never stored.
 *
 * <p>The shared token protects every path except the capability statement (see PatientAccessTokenFilter), until a SMART
 * authorization server exists. The data is synthetic and loaded by an organizer with {@code POST /ode/admin/seed-patient-data}.
 */
@RestController
public class PatientDataController {

    static final String BASE = "/patient-data/fhir";
    private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");
    private static final String NOT_LOADED = "The patient data is not loaded yet. An organizer loads it with POST /ode/admin/seed-patient-data.";

    private final PatientDataStore store;
    private final PatientDataSeedService seedService;
    private final DataVersion dataVersion;
    private final ObjectMapper mapper;
    private final String publicBase;

    public PatientDataController(PatientDataStore store, PatientDataSeedService seedService, DataVersion dataVersion, ObjectMapper mapper, FacadeProperties props) {
        this.store = store;
        this.seedService = seedService;
        this.dataVersion = dataVersion;
        this.mapper = mapper;
        this.publicBase = props.publicBaseUrl().replaceAll("/+$", "") + BASE;
    }

    @GetMapping(BASE + "/{type}/{id}")
    public ResponseEntity<JsonNode> read(@PathVariable String type, @PathVariable String id) {
        if (!PatientDataSearch.TYPES.contains(type)) {
            return unsupportedType(type);
        }
        var snapshot = store.current();
        if (snapshot.isEmpty()) {
            return outcome(HttpStatus.NOT_FOUND, "not-found", "error", NOT_LOADED);
        }
        return snapshot.get().find(type, id).<ResponseEntity<JsonNode>>map(this::ok)
                .orElseGet(() -> outcome(HttpStatus.NOT_FOUND, "not-found", "error", type + "/" + id + " is not available here."));
    }

    @GetMapping(BASE + "/{type}")
    public ResponseEntity<JsonNode> search(@PathVariable String type, HttpServletRequest request) {
        if (!PatientDataSearch.TYPES.contains(type)) {
            return unsupportedType(type);
        }
        Map<String, List<String>> params = new LinkedHashMap<>();
        request.getParameterMap().forEach((k, v) -> params.put(k, Arrays.asList(v)));
        var snapshot = store.current();
        PatientDataSearch.Result result = PatientDataSearch.search(type,
                snapshot.orElse(new PatientDataStore.Snapshot("", java.time.Instant.EPOCH, List.of())), params);

        ObjectNode bundle = mapper.createObjectNode();
        bundle.put("resourceType", "Bundle");
        bundle.put("type", "searchset");
        bundle.put("total", result.matches().size());
        ArrayNode links = bundle.putArray("link");
        links.addObject().put("relation", "self").put("url", publicBase + "/" + type + query(params, result.offset()));
        int nextOffset = result.offset() + result.page().size();
        if (nextOffset < result.matches().size()) {
            links.addObject().put("relation", "next").put("url", publicBase + "/" + type + query(params, nextOffset));
        }
        ArrayNode entries = bundle.putArray("entry");
        for (JsonNode r : result.page()) {
            add(entries, r, "match");
        }
        for (JsonNode r : result.included()) {
            add(entries, r, "include");
        }
        if (snapshot.isEmpty()) { // an empty answer here means "nothing loaded", not "no match": say so
            ObjectNode e = entries.addObject();
            e.set("resource", outcomeBody("information", "informational", NOT_LOADED));
            e.putObject("search").put("mode", "outcome");
        }
        return ok(bundle);
    }

    private void add(ArrayNode entries, JsonNode r, String mode) {
        ObjectNode e = entries.addObject();
        e.put("fullUrl", publicBase + "/" + r.path("resourceType").asText() + "/" + r.path("id").asText());
        e.set("resource", r);
        e.putObject("search").put("mode", mode);
    }

    /** The query string of this search with _offset set (left out at 0), parameters in the order the client sent them. */
    private static String query(Map<String, List<String>> params, int offset) {
        StringJoiner q = new StringJoiner("&", "?", "");
        q.setEmptyValue("");
        params.forEach((k, vs) -> {
            if (!k.equals("_offset")) {
                vs.forEach(v -> q.add(enc(k) + "=" + enc(v)));
            }
        });
        if (offset > 0) {
            q.add("_offset=" + offset);
        }
        return q.toString();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    /** Organizer only (shared token, under /ode/**): load or reload the patient charts from the pinned data commit, or the newest with data=latest. */
    @PostMapping("/ode/admin/seed-patient-data")
    public PatientDataSeedService.SeedResult seed(@RequestParam(required = false) String data) {
        return seedService.seed(dataVersion.choose(data));
    }

    @ExceptionHandler(PatientDataSearch.BadSearch.class)
    ResponseEntity<JsonNode> badSearch(PatientDataSearch.BadSearch e) {
        return outcome(HttpStatus.BAD_REQUEST, "not-supported", "error", e.getMessage());
    }

    private ResponseEntity<JsonNode> unsupportedType(String type) {
        return outcome(HttpStatus.NOT_FOUND, "not-supported", "error", "This base does not serve " + type + ". Supported: "
                + String.join(", ", PatientDataSearch.TYPES) + ".");
    }

    private ResponseEntity<JsonNode> ok(JsonNode body) {
        return ResponseEntity.ok().contentType(FHIR_JSON).cacheControl(CacheControl.noCache()).body(body);
    }

    private ResponseEntity<JsonNode> outcome(HttpStatus status, String code, String severity, String text) {
        return ResponseEntity.status(status).contentType(FHIR_JSON).body(outcomeBody(severity, code, text));
    }

    private ObjectNode outcomeBody(String severity, String code, String text) {
        ObjectNode o = mapper.createObjectNode();
        o.put("resourceType", "OperationOutcome");
        ObjectNode issue = o.putArray("issue").addObject();
        issue.put("severity", severity);
        issue.put("code", code);
        issue.putObject("details").put("text", text);
        return o;
    }
}

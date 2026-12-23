package org.ohia.facade.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.ohia.facade.config.FacadeProperties;
import org.ohia.facade.patientaccess.PatientAccessSearch;
import org.ohia.facade.provideraccess.ProviderAccessRules;
import org.ohia.facade.provideraccess.ProviderAccessSeedService;
import org.ohia.facade.provideraccess.ProviderAccessStore;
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
 * The payer's Provider Access base, {@code /provider-access/fhir} (UC07 interaction 2): this server plays the dental plan
 * and a practice reads the plan's record of a member on its attribution list. Read and search only. The standard's bulk
 * export ({@code Group/[id]/$davinci-data-export}) is NOT implemented; the capability statement says so.
 *
 * <p>Every request but the capability statement needs the shared token (ProviderAccessTokenFilter) AND the header
 * {@code X-Requesting-Provider-NPI}, in which the caller names its practice. What it then sees is decided by
 * {@link ProviderAccessRules}: its own lists, its attributed members and their coverage and claims. Anything else reads as
 * not found, so a practice cannot learn that a member it is not attributed to exists.
 */
@RestController
public class ProviderAccessController {

    static final String BASE = "/provider-access/fhir";
    private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");
    private static final Set<String> GROUP_PARAMS = Set.of("identifier", "_id", "_count", "_format");
    private static final String NOT_LOADED = "The plan's Provider Access data is not loaded yet. An organizer loads it with POST /ode/admin/seed-provider-access.";

    private final ProviderAccessStore store;
    private final ProviderAccessSeedService seedService;
    private final DataVersion dataVersion;
    private final ObjectMapper mapper;
    private final String publicBase;
    private final String statement;

    public ProviderAccessController(ProviderAccessStore store, ProviderAccessSeedService seedService, DataVersion dataVersion, ObjectMapper mapper, FacadeProperties props) {
        this.store = store;
        this.seedService = seedService;
        this.dataVersion = dataVersion;
        this.mapper = mapper;
        String root = props.publicBaseUrl().replaceAll("/+$", "");
        this.publicBase = root + BASE;
        try (InputStream in = ProviderAccessController.class.getResourceAsStream("/capability/provider-access-capability-statement.json")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("{{BASE}}", root);
            mapper.readTree(text); // a broken file must stop the start-up, not be served
            this.statement = text;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @GetMapping(BASE + "/metadata")
    public ResponseEntity<String> metadata() {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/fhir+json;charset=UTF-8")).cacheControl(CacheControl.noCache()).body(statement);
    }

    /** Thrown when the caller has not named its practice. Answered as 403 with an OperationOutcome. */
    static final class NoPractice extends RuntimeException {
    }

    private String practice(HttpServletRequest request) {
        String npi = request.getHeader(ProviderAccessRules.NPI_HEADER);
        if (!ProviderAccessRules.validNpi(npi)) {
            throw new NoPractice();
        }
        return npi;
    }

    @GetMapping(BASE + "/{type}/{id}")
    public ResponseEntity<JsonNode> read(@PathVariable String type, @PathVariable String id, HttpServletRequest request) {
        String npi = practice(request);
        if (!ProviderAccessRules.TYPES.contains(type)) {
            return unsupportedType(type);
        }
        var snapshot = store.current();
        if (snapshot.isEmpty()) {
            return outcome(HttpStatus.NOT_FOUND, "not-found", "error", NOT_LOADED);
        }
        Set<String> members = ProviderAccessRules.members(snapshot.get().resources(), npi);
        return snapshot.get().find(type, id).filter(r -> ProviderAccessRules.visible(r, npi, members)).<ResponseEntity<JsonNode>>map(this::ok)
                .orElseGet(() -> outcome(HttpStatus.NOT_FOUND, "not-found", "error", type + "/" + id + " is not available to this practice."));
    }

    @GetMapping(BASE + "/{type}")
    public ResponseEntity<JsonNode> search(@PathVariable String type, HttpServletRequest request) {
        String npi = practice(request);
        if (!ProviderAccessRules.TYPES.contains(type)) {
            return unsupportedType(type);
        }
        Map<String, List<String>> params = new LinkedHashMap<>();
        request.getParameterMap().forEach((k, v) -> params.put(k, Arrays.asList(v)));
        var snapshot = store.current();
        List<JsonNode> all = snapshot.map(ProviderAccessStore.Snapshot::resources).orElse(List.of());
        Set<String> members = ProviderAccessRules.members(all, npi);
        List<JsonNode> mine = all.stream().filter(r -> type.equals(r.path("resourceType").asText()) && ProviderAccessRules.visible(r, npi, members)).toList();
        List<JsonNode> page;
        int total;
        if ("Group".equals(type)) {
            page = groups(mine, params);
            total = page.size();
        } else {
            PatientAccessSearch.Result result = PatientAccessSearch.search(type, mine, params);
            page = result.page();
            total = result.total();
        }

        ObjectNode bundle = mapper.createObjectNode();
        bundle.put("resourceType", "Bundle");
        bundle.put("type", "searchset");
        bundle.put("total", total);
        String query = request.getQueryString();
        bundle.putArray("link").addObject().put("relation", "self").put("url", publicBase + "/" + type + (query == null || query.isBlank() ? "" : "?" + query));
        ArrayNode entries = bundle.putArray("entry");
        for (JsonNode r : page) {
            ObjectNode e = entries.addObject();
            e.put("fullUrl", publicBase + "/" + type + "/" + r.path("id").asText());
            e.set("resource", r);
            e.putObject("search").put("mode", "match");
        }
        if (snapshot.isEmpty()) { // an empty answer here means "nothing loaded", not "no match": say so
            ObjectNode e = entries.addObject();
            e.set("resource", outcomeBody("information", "informational", NOT_LOADED));
            e.putObject("search").put("mode", "outcome");
        }
        return ok(bundle);
    }

    /** Group search: {@code identifier} (system|value, |value or value) and {@code _id}. Anything else is refused, never ignored. */
    private static List<JsonNode> groups(List<JsonNode> mine, Map<String, List<String>> params) {
        for (String name : params.keySet()) {
            if (!GROUP_PARAMS.contains(name)) {
                throw new PatientAccessSearch.BadSearch("Group search supports only identifier and _id here, not '" + name + "'.");
            }
        }
        return mine.stream().filter(g -> {
            for (String token : params.getOrDefault("identifier", List.of())) {
                int bar = token.indexOf('|');
                String system = bar < 0 ? null : token.substring(0, bar);
                String value = bar < 0 ? token : token.substring(bar + 1);
                boolean hit = false;
                for (JsonNode i : g.path("identifier")) {
                    hit |= (system == null || system.isEmpty() || system.equals(i.path("system").asText())) && value.equals(i.path("value").asText());
                }
                if (!hit) {
                    return false;
                }
            }
            for (String id : params.getOrDefault("_id", List.of())) {
                if (!Arrays.asList(id.split(",")).contains(g.path("id").asText())) {
                    return false;
                }
            }
            return true;
        }).toList();
    }

    /** Organizer only (shared token, under /ode/**): load or reload the plan's Provider Access data from the pinned data commit, or the newest with data=latest. */
    @PostMapping("/ode/admin/seed-provider-access")
    public ProviderAccessSeedService.SeedResult seed(@RequestParam(required = false) String data) {
        return seedService.seed(dataVersion.choose(data));
    }

    @ExceptionHandler(PatientAccessSearch.BadSearch.class)
    ResponseEntity<JsonNode> badSearch(PatientAccessSearch.BadSearch e) {
        return outcome(HttpStatus.BAD_REQUEST, "not-supported", "error", e.getMessage());
    }

    @ExceptionHandler(NoPractice.class)
    ResponseEntity<JsonNode> noPractice(NoPractice e) {
        return outcome(HttpStatus.FORBIDDEN, "forbidden", "error", "Name the practice you are asking for: send the header " + ProviderAccessRules.NPI_HEADER
                + " with its 10-digit NPI. A practice sees only the members on its attribution list.");
    }

    private ResponseEntity<JsonNode> unsupportedType(String type) {
        return outcome(HttpStatus.NOT_FOUND, "not-supported", "error", "This base serves only Group, Patient, Coverage, Organization, Practitioner and ExplanationOfBenefit, not " + type + ".");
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

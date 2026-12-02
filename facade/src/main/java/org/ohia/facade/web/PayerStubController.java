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
import java.util.List;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.common.UpstreamException;
import org.ohia.facade.config.FacadeProperties;
import org.ohia.facade.payer.CoverageRequirements;
import org.ohia.facade.payer.PayerSeedService;
import org.ohia.facade.payer.IntakeService;
import org.ohia.facade.payer.PlanRule;
import org.ohia.facade.payer.PriorAuthService;
import org.ohia.facade.payer.PriorAuthStore;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The dental plan's side of prior authorization (UC07 interaction 2). This server plays the plan.
 *
 * <ul>
 * <li>CRD: {@code GET /cds-services} (open discovery) and {@code POST /cds-services/{id}} (CDS Hooks order-sign).</li>
 * <li>DTR: {@code /payer/fhir/Questionnaire} read, search by url, and {@code $questionnaire-package}.</li>
 * <li>PAS: {@code POST /payer/fhir/Claim/$submit}, a fixed-answer stub (see PriorAuthService).</li>
 * <li>For the page and the organizer, under /ode: the plan's list of requests, each request's record, Bundle, answer
 *     and documents, and loading this server's sample request.</li>
 * </ul>
 * Everything but discovery and the capability statement needs the shared token (PayerTokenFilter, OdeTokenFilter).
 */
@RestController
public class PayerStubController {

    static final String BASE = "/payer/fhir";
    private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");
    private static final int MAX_BODY = 5_000_000;

    private final CoverageRequirements crd;
    private final PayerSeedService seed;
    private final PriorAuthService pas;
    private final PriorAuthStore store;
    private final ObjectMapper mapper;
    private final String statement;
    private final IntakeService intake;
    private final String base;

    public PayerStubController(CoverageRequirements crd, PayerSeedService seed, PriorAuthService pas, PriorAuthStore store, ObjectMapper mapper, FacadeProperties props,
            IntakeService intake) {
        this.intake = intake;
        this.crd = crd;
        this.seed = seed;
        this.pas = pas;
        this.store = store;
        this.mapper = mapper;
        this.base = props.publicBaseUrl().replaceAll("/+$", "");
        try (InputStream in = PayerStubController.class.getResourceAsStream("/capability/payer-capability-statement.json")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("{{BASE}}", props.publicBaseUrl().replaceAll("/+$", ""));
            mapper.readTree(text); // a broken file must stop the start-up, not be served
            this.statement = text;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String body(HttpServletRequest request) throws IOException {
        byte[] bytes = request.getInputStream().readNBytes(MAX_BODY + 1);
        if (bytes.length > MAX_BODY) {
            throw new BadDataException("The body is larger than " + MAX_BODY + " bytes.");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ CRD (CDS Hooks)

    @GetMapping("/cds-services")
    public ResponseEntity<JsonNode> discovery() {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noCache()).body(crd.discovery());
    }

    @PostMapping("/cds-services/{id}")
    public ResponseEntity<JsonNode> hook(@PathVariable String id, HttpServletRequest request) throws IOException {
        PlanRule rule = PlanRule.byService(id);
        if (rule == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                    .body(mapper.createObjectNode().put("error", "No such service. GET /cds-services lists the ones this server offers."));
        }
        try {
            JsonNode in = mapper.readTree(body(request));
            ObjectNode answer = rule == PlanRule.DENTAQUEST ? crd.evaluate(in) : crd.evaluate(in, rule, canonical(seed.questionnaire(rule)));
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").body(answer);
        } catch (BadDataException | IOException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                    .body(mapper.createObjectNode().put("error", e instanceof BadDataException ? e.getMessage() : "The body is not valid JSON."));
        }
    }

    // ------------------------------------------------------------------ DTR

    @GetMapping(BASE + "/metadata")
    public ResponseEntity<String> metadata() {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/fhir+json;charset=UTF-8")).cacheControl(CacheControl.noCache()).body(statement);
    }

    /** Where a caller finds a plan's Questionnaire: its own url when it has one, otherwise its address on this server. */
    private String canonical(JsonNode q) {
        return q.path("url").isTextual() ? q.get("url").asText() : base + BASE + "/Questionnaire/" + q.path("id").asText();
    }

    private List<JsonNode> allQuestionnaires() {
        List<JsonNode> out = new java.util.ArrayList<>();
        for (PlanRule r : PlanRule.ALL) {
            out.add(seed.questionnaire(r));
        }
        return out;
    }

    @GetMapping(BASE + "/Questionnaire/{id}")
    public ResponseEntity<JsonNode> questionnaire(@PathVariable String id) {
        return allQuestionnaires().stream().filter(q -> id.equals(q.path("id").asText())).findFirst().map(q -> fhir(HttpStatus.OK, q))
                .orElseGet(() -> outcome(HttpStatus.NOT_FOUND, "not-found", "Questionnaire/" + id + " is not held here."));
    }

    @GetMapping(BASE + "/Questionnaire")
    public ResponseEntity<JsonNode> questionnaires(@RequestParam(required = false) String url) {
        ObjectNode bundle = mapper.createObjectNode();
        bundle.put("resourceType", "Bundle");
        bundle.put("type", "searchset");
        ArrayNode entries = mapper.createArrayNode();
        for (JsonNode q : allQuestionnaires()) {
            if (url == null || url.split("\\|")[0].equals(canonical(q))) {
                entries.addObject().set("resource", q);
            }
        }
        bundle.put("total", entries.size());
        if (!entries.isEmpty()) {
            bundle.set("entry", entries);
        }
        return fhir(HttpStatus.OK, bundle);
    }

    /**
     * DTR's {@code $questionnaire-package}: a Parameters with one PackageBundle holding the Questionnaire. This stub has one
     * Questionnaire and returns it whatever order or coverage is passed; if {@code questionnaire} canonicals are passed
     * and none is ours, the answer is an outcome and no package.
     */
    @PostMapping(BASE + "/Questionnaire/$questionnaire-package")
    public ResponseEntity<JsonNode> questionnairePackage(HttpServletRequest request) throws IOException {
        JsonNode in;
        try {
            in = mapper.readTree(body(request));
        } catch (IOException e) {
            return outcome(HttpStatus.BAD_REQUEST, "invalid", "The body is not valid JSON.");
        }
        if (in == null || !"Parameters".equals(in.path("resourceType").asText())) {
            return outcome(HttpStatus.BAD_REQUEST, "invalid", "$questionnaire-package takes a Parameters resource.");
        }
        List<JsonNode> held = allQuestionnaires();
        List<String> wanted = new java.util.ArrayList<>();
        for (JsonNode p : in.path("parameter")) {
            if ("questionnaire".equals(p.path("name").asText())) {
                wanted.add(p.path("valueCanonical").asText("").split("\\|")[0]);
            }
        }
        // nothing named: the first plan's Questionnaire, as before there was a second plan
        List<JsonNode> chosen = wanted.isEmpty() ? List.of(held.get(0)) : held.stream().filter(q -> wanted.contains(canonical(q))).toList();
        ObjectNode out = mapper.createObjectNode();
        out.put("resourceType", "Parameters");
        ArrayNode parameters = out.putArray("parameter");
        if (chosen.isEmpty()) {
            parameters.addObject().put("name", "outcome").set("resource", outcomeBody("warning", "not-found",
                    "None of the requested Questionnaires is held here. This server holds: " + String.join(", ", held.stream().map(this::canonical).toList())));
            return fhir(HttpStatus.OK, out);
        }
        for (JsonNode q : chosen) {
            ObjectNode pack = mapper.createObjectNode();
            pack.put("resourceType", "Bundle");
            pack.put("type", "collection");
            pack.putArray("entry").addObject().put("fullUrl", canonical(q)).set("resource", q);
            parameters.addObject().put("name", "PackageBundle").set("resource", pack);
        }
        return fhir(HttpStatus.OK, out);
    }

    // ------------------------------------------------------------------ PAS

    @PostMapping(BASE + "/Claim/$submit")
    public ResponseEntity<String> submit(HttpServletRequest request) throws IOException {
        try {
            PriorAuthService.Result result = pas.submit(body(request));
            return ResponseEntity.ok().contentType(FHIR_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").header("X-Prior-Authorization-Record", result.id()).body(result.responseBundle());
        } catch (BadDataException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).contentType(FHIR_JSON).body(outcomeBody("error", "invalid", e.getMessage()).toString());
        }
    }

    /**
     * BeneCare's address (UC03): takes a Connecticut HUSKY dental request in, assigns it and hands it to Gainwell. The
     * answer is Gainwell's, relayed. {@code X-Assignment} is BeneCare's number for it.
     */
    @PostMapping("/payer/benecare/fhir/Claim/$submit")
    public ResponseEntity<String> benecare(HttpServletRequest request) throws IOException {
        try {
            IntakeService.Handed handed = intake.assign(body(request));
            IntakeService.Assignment a = handed.assignment();
            if (!"assigned".equals(a.outcome())) {
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).contentType(FHIR_JSON).header("X-Assignment", a.number())
                        .body(outcomeBody("error", "transient", "BeneCare assigned the request (" + a.number() + ") but Gainwell did not accept it: " + a.outcome() + ".").toString());
            }
            String answer = handed.responseBundle() != null ? handed.responseBundle()
                    : outcomeBody("information", "informational", "BeneCare assigned the request (" + a.number() + ") and Gainwell accepted it. Gainwell's answer was too long to relay here.").toString();
            ResponseEntity.BodyBuilder b = ResponseEntity.ok().contentType(FHIR_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").header("X-Assignment", a.number());
            if (a.recordId() != null) {
                b.header("X-Prior-Authorization-Record", a.recordId());
            }
            return b.body(answer);
        } catch (BadDataException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).contentType(FHIR_JSON).body(outcomeBody("error", "invalid", e.getMessage()).toString());
        }
    }

    /** Gainwell's address (UC03): approves a Connecticut HUSKY dental request. BeneCare hands requests here; a partner playing BeneCare can too. */
    @PostMapping("/payer/gainwell/fhir/Claim/$submit")
    public ResponseEntity<String> gainwell(HttpServletRequest request) throws IOException {
        try {
            String body = body(request);
            JsonNode claim = null;
            for (JsonNode e : mapper.readTree(body).path("entry")) {
                claim = claim == null && "Claim".equals(e.path("resource").path("resourceType").asText()) ? e.get("resource") : claim;
            }
            List<String> codes = new java.util.ArrayList<>();
            (claim == null ? mapper.createArrayNode() : claim.path("item")).forEach(i -> codes.add(i.path("productOrService").path("coding").path(0).path("code").asText("")));
            if (claim != null && PlanRule.forCodes(codes) != PlanRule.CTDHP) {
                throw new BadDataException("Gainwell approves requests for the Connecticut HUSKY dental plan only.");
            }
            PriorAuthService.Result result = pas.submit(body);
            return ResponseEntity.ok().contentType(FHIR_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").header("X-Prior-Authorization-Record", result.id()).body(result.responseBundle());
        } catch (BadDataException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).contentType(FHIR_JSON).body(outcomeBody("error", "invalid", e.getMessage()).toString());
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).contentType(FHIR_JSON).body(outcomeBody("error", "invalid", "The body is not valid JSON.").toString());
        }
    }

    /** BeneCare's assignments, newest first. */
    @GetMapping("/ode/payer/assignments")
    public ResponseEntity<List<IntakeService.Assignment>> assignments(@RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").body(intake.recent(Math.max(1, Math.min(limit, 200))));
    }

    // ------------------------------------------------------------------ for the page and the organizer

    /** The plans this server stands in for, so the page knows whom it can ask about a patient. */
    @GetMapping("/ode/payer/plans")
    public ResponseEntity<List<PlanRule>> plans() {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").body(PlanRule.ALL);
    }

    @PostMapping("/ode/admin/load-sample-pa")
    public ResponseEntity<JsonNode> loadSample(@RequestParam(defaultValue = "dentaquest") String plan) throws IOException {
        PlanRule rule = PlanRule.byId(plan);
        if (rule == null) {
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON).body(mapper.createObjectNode().put("error", "Unknown plan. Use dentaquest or ctdhp."));
        }
        try {
            PriorAuthService.Result result = seed.loadSample(rule);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(mapper.valueToTree(store.load(result.id()).orElseThrow()));
        } catch (UpstreamException e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).contentType(MediaType.APPLICATION_JSON).body(mapper.createObjectNode().put("error", e.getMessage()));
        }
    }

    /** @param memberId only requests for a member who carries this identifier value (exact match); all if absent */
    @GetMapping("/ode/payer/prior-authorizations")
    public ResponseEntity<List<PriorAuthStore.Record>> list(@RequestParam(required = false) String memberId, @RequestParam(defaultValue = "50") int limit) {
        int n = Math.max(1, Math.min(limit, 100));
        List<PriorAuthStore.Record> rows = store.recent(1000).stream().filter(r -> memberId == null || memberId.isBlank() || r.memberIds().contains(memberId)).limit(n).toList();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").body(rows);
    }

    @GetMapping("/ode/payer/prior-authorizations/{id}")
    public ResponseEntity<PriorAuthStore.Record> one(@PathVariable String id) {
        return store.load(id).map(r -> ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").body(r))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /** The request Bundle exactly as received ({@code request}) or the answer sent ({@code response}). Sender-controlled JSON: the page inserts every value as text. */
    @GetMapping("/ode/payer/prior-authorizations/{id}/{which:request|response}")
    public ResponseEntity<byte[]> exchange(@PathVariable String id, @PathVariable String which) {
        return store.file(id, which + ".json").map(b -> ResponseEntity.ok().contentType(FHIR_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").header("X-Content-Type-Options", "nosniff").body(b))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * A supporting document. Shown inline ONLY if the bytes really are a JPEG or PNG; a plain-text note the record marks
     * as text is sent as text/plain (never HTML); anything else is a forced download.
     */
    @GetMapping("/ode/payer/prior-authorizations/{id}/documents/{fileKey}")
    public ResponseEntity<byte[]> document(@PathVariable String id, @PathVariable String fileKey) {
        PriorAuthStore.Record record = store.load(id).orElse(null);
        PriorAuthStore.Document doc = record == null ? null : record.documents().stream().filter(d -> fileKey.equals(d.fileKey())).findFirst().orElse(null);
        byte[] bytes = doc == null || !PriorAuthStore.validKey(fileKey) ? null : store.file(id, fileKey + ".bin").orElse(null);
        if (bytes == null) {
            return ResponseEntity.notFound().build();
        }
        if (doc.text()) {
            return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/plain;charset=UTF-8")).header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CONTENT_DISPOSITION, "inline").body(bytes);
        }
        return doc.viewable() ? ImageResponse.of(bytes, true, fileKey) : ImageResponse.attachment(bytes, doc.declaredContentType(), fileKey);
    }

    private ResponseEntity<JsonNode> fhir(HttpStatus status, JsonNode body) {
        return ResponseEntity.status(status).contentType(FHIR_JSON).cacheControl(CacheControl.noCache()).body(body);
    }

    private ResponseEntity<JsonNode> outcome(HttpStatus status, String code, String text) {
        return fhir(status, outcomeBody("error", code, text));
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

package org.ohia.facade.payer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.ohia.facade.arexclient.ArexClient;
import org.ohia.facade.arexclient.FhirRefs;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.receive.ImageSniffer;
import org.ohia.facade.receive.ReceivePullExecutor;
import org.ohia.facade.receive.ReceiptStore;
import org.ohia.facade.seed.SeedService;
import org.springframework.stereotype.Service;

/**
 * The payer stub's prior-authorization decision (UC07 interaction 2, Da Vinci PAS {@code Claim/$submit}).
 *
 * <p>It is a FIXED-ANSWER stub (owner's decision, 2026-11-30): every well-formed request is approved in full, at once,
 * with a prior-authorization number and a validity of 180 days, each service line "certified in total" (X12 306 A1).
 * There is no denial, pend or partial path, and nothing here applies a clinical rule. The supporting documents named by
 * the request's ARex manifest are retrieved AFTER the answer and their result is recorded on the request; the approval
 * does not wait for them and does not depend on them. That is unlike a real payer and the record says so.
 */
@Service
public class PriorAuthService {

    public static final int VALID_DAYS = 180;
    static final String PAS = "http://hl7.org/fhir/us/davinci-pas/StructureDefinition/";
    static final String NPI = "http://hl7.org/fhir/sid/us-npi";
    /** The sample request's identifier and the number the UC07 data gives its approval, so the claims that follow carry the same one. */
    static final String SAMPLE_REQUEST = "PA-REQ-2026-UC07-001";
    static final String SAMPLE_NUMBER = "TX-DQ-PA-2026-061204";
    private static final String AREX = "http://fhir.onyxhealth.io/us/arex/StructureDefinition/";

    /** What the caller gets back and where the plan filed it. */
    public record Result(String id, String responseBundle) {
    }

    private final PriorAuthStore store;
    private final ArexClient arex;
    private final ReceivePullExecutor executor;
    private final ObjectMapper mapper;
    private final Clock clock;

    public PriorAuthService(PriorAuthStore store, ArexClient arex, ReceivePullExecutor executor, ObjectMapper mapper, Clock clock) {
        this.store = store;
        this.arex = arex;
        this.executor = executor;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** A request posted by a partner: answered at once, documents retrieved from the sender afterwards. */
    public Result submit(String body) {
        return decide(body, "partner", null);
    }

    /** This server's own sample: the same decision, with the documents taken from the files given (their digests still checked). */
    public Result submitSample(String body, Map<String, byte[]> localDocuments) {
        return decide(body, "sample", localDocuments);
    }

    /** A request BeneCare took in and assigned to this server's Gainwell seat. {@code assignment} is BeneCare's line for the record. */
    public Result decideAssigned(String body, String source, Map<String, byte[]> local, String assignment) {
        return decide(body, source, local, assignment);
    }

    private Result decide(String body, String source, Map<String, byte[]> local) {
        return decide(body, source, local, null);
    }

    private Result decide(String body, String source, Map<String, byte[]> local, String assignment) {
        JsonNode bundle;
        try {
            bundle = mapper.readTree(body);
        } catch (IOException e) {
            throw new BadDataException("The body is not valid JSON.");
        }
        if (bundle == null || !"Bundle".equals(bundle.path("resourceType").asText()) || !bundle.path("entry").isArray() || bundle.get("entry").isEmpty()) {
            throw new BadDataException("Claim/$submit takes a FHIR Bundle with the Claim and the resources it refers to.");
        }
        List<JsonNode> resources = new ArrayList<>();
        Map<String, JsonNode> byRef = new HashMap<>();
        for (JsonNode e : bundle.get("entry")) {
            JsonNode r = e.path("resource");
            if (r.isObject()) {
                resources.add(r);
                byRef.put(r.path("resourceType").asText() + "/" + r.path("id").asText(), r);
            }
        }
        JsonNode claim = resources.stream().filter(r -> "Claim".equals(r.path("resourceType").asText())).findFirst()
                .orElseThrow(() -> new BadDataException("The Bundle holds no Claim."));
        if (!"preauthorization".equals(claim.path("use").asText())) {
            throw new BadDataException("The Claim's use must be preauthorization; it is '" + claim.path("use").asText() + "'.");
        }
        if (!claim.path("item").isArray() || claim.get("item").isEmpty()) {
            throw new BadDataException("The Claim names no service (Claim.item is empty).");
        }

        String id = UUID.randomUUID().toString();
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        String requestId = requestId(claim);
        List<String> codes = new ArrayList<>();
        claim.get("item").forEach(i -> codes.add(i.path("productOrService").path("coding").path(0).path("code").asText("")));
        PlanRule rule = PlanRule.forCodes(codes);
        String number = rule.sampleRequestId().equals(requestId) ? rule.sampleNumber() : rule.numberPrefix() + id.substring(0, 8).toUpperCase();
        String from = today.toString();
        String to = today.plusDays(rule.validDays()).toString();
        String disposition = "Approved in full: " + String.join(", ", codes) + ". Authorization is not a guarantee of payment; payment depends on eligibility and benefits at the time of service.";

        ObjectNode response = claimResponse(claim, id, number, from, to, disposition);
        ObjectNode out = mapper.createObjectNode();
        out.put("resourceType", "Bundle");
        out.put("type", "collection");
        out.put("timestamp", clock.instant().toString());
        ArrayNode entries = out.putArray("entry");
        entries.addObject().put("fullUrl", "urn:uuid:" + id).set("resource", response);
        for (String ref : List.of(claim.path("patient").path("reference").asText(), claim.path("insurer").path("reference").asText(), claim.path("provider").path("reference").asText())) {
            JsonNode r = byRef.get(FhirRefs.normalize(ref));
            if (r != null) {
                entries.addObject().set("resource", r);
            }
        }
        String responseJson = out.toString();

        JsonNode patient = byRef.get(FhirRefs.normalize(claim.path("patient").path("reference").asText()));
        JsonNode practice = byRef.get(FhirRefs.normalize(claim.path("provider").path("reference").asText()));
        List<String> memberIds = new ArrayList<>();
        if (patient != null) {
            patient.path("identifier").forEach(i -> memberIds.add(i.path("value").asText()));
        }
        String npi = null;
        if (practice != null) {
            for (JsonNode i : practice.path("identifier")) {
                npi = NPI.equals(i.path("system").asText()) ? i.path("value").asText() : npi;
            }
        }
        List<JsonNode> entriesToFetch = documentEntries(claim, resources, byRef);
        List<String> notes = new ArrayList<>();
        notes.add("Decided by a fixed-answer stub: every well-formed request is approved in full at once. No clinical rule was applied and the documents were not reviewed.");
        if ("sample".equals(source)) {
            notes.add("This server's own sample request, loaded by an organizer. No practice submitted it, and its documents were copied from this server's files, not retrieved from a sender.");
        }
        List<String> hops = rule.hops();
        if (rule == PlanRule.CTDHP) {
            hops = List.of(assignment != null ? assignment : "Not assigned by BeneCare on this server: the request was sent straight to Gainwell", rule.hops().get(1));
            notes.add(assignment != null
                    ? "BeneCare and Gainwell are separate parties with separate addresses on this server. BeneCare took this request in and assigned it; Gainwell approved it. Both seats were played by this server, so the hand-over between them happened inside it."
                    : "This request came straight to Gainwell's address. In the Connecticut plan a request goes to BeneCare first, which assigns it.");
        }
        if (entriesToFetch.isEmpty()) {
            notes.add("The request names no ARex manifest of supporting documents, so there was nothing to retrieve.");
        }
        List<PriorAuthStore.Document> docs = local == null ? List.of() : localDocuments(id, entriesToFetch, local);
        boolean wait = local == null && !entriesToFetch.isEmpty();
        PriorAuthStore.Record record = new PriorAuthStore.Record(id, clock.instant(), source, requestId, name(claim.path("patient"), patient), memberIds,
                name(claim.path("provider"), practice), npi, codes, "complete", disposition, number, from, to, docs, wait ? "pending" : "complete", notes, rule.id(), hops);
        store.saveFile(id, "request.json", body.getBytes(StandardCharsets.UTF_8));
        store.saveFile(id, "response.json", responseJson.getBytes(StandardCharsets.UTF_8));
        store.save(record);
        if (wait) {
            JsonNode manifest = manifestOf(claim, resources, byRef);
            executor.run(() -> retrieve(record, manifest, entriesToFetch));
        }
        return new Result(id, responseJson);
    }

    private static String requestId(JsonNode claim) {
        String first = null;
        for (JsonNode i : claim.path("identifier")) {
            String v = i.path("value").asText(null);
            if (v != null && i.path("system").asText().endsWith("pa-request-id")) {
                return v;
            }
            first = first == null ? v : first;
        }
        return first;
    }

    private ObjectNode claimResponse(JsonNode claim, String id, String number, String from, String to, String disposition) {
        ObjectNode r = mapper.createObjectNode();
        r.put("resourceType", "ClaimResponse");
        r.put("id", id);
        r.putObject("meta").putArray("profile").add(PAS + "profile-claimresponse");
        r.putArray("identifier").addObject().put("system", "urn:ohia:test-server:pa-response-id").put("value", number + "-R1");
        r.put("status", "active");
        r.set("type", claim.path("type"));
        r.put("use", "preauthorization");
        r.set("patient", claim.path("patient"));
        r.put("created", clock.instant().toString());
        r.set("insurer", claim.path("insurer"));
        r.set("requestor", claim.path("provider"));
        ObjectNode request = r.putObject("request");
        JsonNode first = claim.path("identifier").path(0);
        if (first.isObject()) {
            request.set("identifier", first);
        }
        if (claim.path("id").isTextual()) {
            request.put("reference", "Claim/" + claim.get("id").asText());
        }
        r.put("outcome", "complete");
        r.put("disposition", disposition);
        r.put("preAuthRef", number);
        r.putObject("preAuthPeriod").put("start", from).put("end", to);
        ArrayNode items = r.putArray("item");
        for (JsonNode i : claim.get("item")) {
            ObjectNode item = items.addObject();
            ArrayNode ext = item.putArray("extension");
            ext.addObject().put("url", PAS + "extension-itemPreAuthIssueDate").put("valueDate", from);
            ext.addObject().put("url", PAS + "extension-itemPreAuthPeriod").putObject("valuePeriod").put("start", from).put("end", to);
            item.put("itemSequence", i.path("sequence").asInt());
            ObjectNode adj = item.putArray("adjudication").addObject();
            ObjectNode action = adj.putArray("extension").addObject();
            action.put("url", PAS + "extension-reviewAction");
            action.putArray("extension").addObject().put("url", PAS + "extension-reviewActionCode").putObject("valueCodeableConcept").putArray("coding").addObject()
                    .put("system", "https://codesystem.x12.org/005010/306").put("code", "A1").put("display", "Certified in total");
            adj.putObject("category").putArray("coding").addObject().put("system", "http://terminology.hl7.org/CodeSystem/adjudication").put("code", "submitted");
        }
        return r;
    }

    private static boolean hasProfile(JsonNode r, String name) {
        for (JsonNode p : r.path("meta").path("profile")) {
            if (p.asText().equals(AREX + name)) {
                return true;
            }
        }
        return false;
    }

    /** The manifest the Claim points at (F26: supportingInfo references the List), else the only manifest in the Bundle. */
    private static JsonNode manifestOf(JsonNode claim, List<JsonNode> resources, Map<String, JsonNode> byRef) {
        for (JsonNode s : claim.path("supportingInfo")) {
            JsonNode target = byRef.get(FhirRefs.normalize(s.path("valueReference").path("reference").asText()));
            if (target != null && "List".equals(target.path("resourceType").asText()) && hasProfile(target, "arex-manifest")) {
                return target;
            }
        }
        List<JsonNode> all = resources.stream().filter(r -> "List".equals(r.path("resourceType").asText()) && hasProfile(r, "arex-manifest")).toList();
        return all.size() == 1 ? all.get(0) : null;
    }

    private static List<JsonNode> documentEntries(JsonNode claim, List<JsonNode> resources, Map<String, JsonNode> byRef) {
        JsonNode manifest = manifestOf(claim, resources, byRef);
        if (manifest == null) {
            return List.of();
        }
        Set<String> named = new LinkedHashSet<>();
        manifest.path("entry").forEach(e -> named.add(FhirRefs.normalize(e.path("item").path("reference").asText())));
        List<JsonNode> out = new ArrayList<>();
        for (String ref : named) {
            JsonNode r = byRef.get(ref);
            if (r != null && "DocumentReference".equals(r.path("resourceType").asText()) && hasProfile(r, "arex-content-entry")) {
                out.add(r);
            }
        }
        return out;
    }

    private static String sha256Of(JsonNode attachment) {
        for (JsonNode ext : attachment.path("extension")) {
            if (ext.path("url").asText().endsWith("arex-digest")) {
                for (JsonNode part : ext.path("extension")) {
                    if ("value".equals(part.path("url").asText())) {
                        return part.path("valueString").asText("").toLowerCase();
                    }
                }
            }
        }
        return null;
    }

    private static String title(JsonNode entry) {
        JsonNode att = entry.path("content").path(0).path("attachment");
        if (att.path("title").isTextual()) {
            return att.get("title").asText();
        }
        JsonNode type = entry.path("type");
        return type.path("text").isTextual() ? type.get("text").asText() : type.path("coding").path(0).path("display").asText(entry.path("id").asText());
    }

    private PriorAuthStore.Document saved(String id, JsonNode entry, String key, byte[] bytes, String status) {
        JsonNode att = entry.path("content").path(0).path("attachment");
        String declared = att.path("contentType").asText(null);
        boolean ok = "saved".equals(status);
        String sniffed = ok ? ImageSniffer.sniff(bytes) : null;
        if (ok) {
            store.saveFile(id, key + ".bin", bytes);
        }
        boolean text = ok && sniffed == null && declared != null && declared.split(";")[0].trim().equals("text/plain") && bytes.length <= 200_000;
        return new PriorAuthStore.Document(entry.path("id").asText(), ok ? key : null, title(entry), declared, att.path("size").asLong(-1), sha256Of(att), status,
                bytes == null ? 0 : bytes.length, bytes == null ? null : SeedService.sha256(bytes), sniffed, sniffed != null, text);
    }

    private List<PriorAuthStore.Document> localDocuments(String id, List<JsonNode> entries, Map<String, byte[]> local) {
        List<PriorAuthStore.Document> out = new ArrayList<>();
        for (JsonNode e : entries) {
            byte[] bytes = local.get(e.path("id").asText());
            String declared = sha256Of(e.path("content").path(0).path("attachment"));
            String status = bytes == null ? "missing" : declared != null && declared.equals(SeedService.sha256(bytes)) ? "saved" : "digest-mismatch";
            out.add(saved(id, e, ReceiptStore.safeEntryName(e.path("id").asText()), bytes, status));
        }
        return out;
    }

    /** Retrieves a partner's documents from its ARex server and records how each went. A failure is a result, never an error. */
    private void retrieve(PriorAuthStore.Record pending, JsonNode manifest, List<JsonNode> entries) {
        List<PriorAuthStore.Document> docs = new ArrayList<>();
        List<String> notes = new ArrayList<>(pending.notes());
        try {
            List<ArexClient.ContentRef> refs = new ArrayList<>();
            Map<String, JsonNode> byId = new HashMap<>();
            Map<String, byte[]> got = new HashMap<>();
            for (JsonNode e : entries) {
                JsonNode att = e.path("content").path(0).path("attachment");
                String entryId = e.path("id").asText();
                byId.put(entryId, e);
                if (att.path("url").isTextual() && sha256Of(att) != null && !entryId.isEmpty()) {
                    refs.add(new ArexClient.ContentRef(entryId, att.get("url").asText(), att.path("contentType").asText(null), att.path("size").asLong(-1), sha256Of(att)));
                }
            }
            ArexClient.Outcome outcome = arex.pull(manifest.path("id").asText(null), manifest, refs, (entryId, bytes, type) -> got.put(entryId, bytes));
            Map<String, String> status = new HashMap<>();
            outcome.objects().forEach(o -> status.put(o.entryId(), o.status()));
            Set<String> used = new LinkedHashSet<>();
            for (JsonNode e : entries) {
                String entryId = e.path("id").asText();
                String key = ReceiptStore.safeEntryName(entryId);
                for (int n = 2; !used.add(key); n++) {
                    key = ReceiptStore.safeEntryName(entryId) + "-" + n;
                }
                docs.add(saved(pending.id(), e, key, got.get(entryId), got.containsKey(entryId) ? "saved" : status.getOrDefault(entryId, "not-retrieved")));
            }
            if (outcome.stoppedBecause() != null) {
                notes.add("Retrieving the documents stopped: " + outcome.stoppedBecause() + ".");
            }
            outcome.findings().forEach(f -> notes.add(f.code() + ": " + f.message()));
        } catch (RuntimeException e) {
            notes.add("Retrieving the documents failed (" + e.getClass().getSimpleName() + "). The decision above was already sent.");
        }
        store.save(new PriorAuthStore.Record(pending.id(), pending.receivedAt(), pending.source(), pending.requestId(), pending.member(), pending.memberIds(), pending.practice(),
                pending.practiceNpi(), pending.codes(), pending.outcome(), pending.disposition(), pending.preAuthRef(), pending.validFrom(), pending.validTo(), docs, "complete", notes, pending.plan(), pending.hops()));
    }

    private static String name(JsonNode reference, JsonNode target) {
        if (reference.path("display").isTextual()) {
            return reference.get("display").asText();
        }
        if (target != null) {
            JsonNode n = target.path("name");
            if (n.isTextual()) {
                return n.asText();
            }
            JsonNode first = n.path(0);
            if (first.path("text").isTextual()) {
                return first.get("text").asText();
            }
            List<String> parts = new ArrayList<>();
            first.path("given").forEach(g -> parts.add(g.asText()));
            if (first.path("family").isTextual()) {
                parts.add(first.get("family").asText());
            }
            if (!parts.isEmpty()) {
                return String.join(" ", parts);
            }
        }
        return reference.path("reference").asText(null);
    }
}

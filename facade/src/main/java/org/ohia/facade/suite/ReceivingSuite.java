package org.ohia.facade.suite;

import static org.ohia.facade.suite.SuiteRun.FAIL;
import static org.ohia.facade.suite.SuiteRun.PASS;
import static org.ohia.facade.suite.SuiteRun.SKIP;
import static org.ohia.facade.suite.SuiteRun.WAIT;
import static org.ohia.facade.suite.SuiteRun.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.ohia.facade.arexclient.ArexClient;
import org.ohia.facade.receive.PayerNotifications;
import org.ohia.facade.receive.Receipt;
import org.ohia.facade.receive.ReceiptStore;
import org.ohia.facade.receive.SampleLoader;
import org.ohia.facade.suite.SuiteRun.Def;
import org.ohia.facade.suite.SuiteRun.Group;
import org.ohia.facade.suite.SuiteRun.Test;
import org.springframework.stereotype.Component;

/**
 * "You send to us": one received referral judged step by step, from what this server recorded when it arrived. Every
 * test is structural. Nothing here validates a resource against a profile.
 */
@Component
public class ReceivingSuite {

    public static final String ID = "receiving";

    static final Def STORED = new Def("RCV-1.1", "The Bundle was accepted and stored",
            "This server stored the transaction Bundle exactly as it was sent.", "");
    static final Def REFERRAL = new Def("RCV-1.2", "It carries a referral request",
            "The Bundle holds a ServiceRequest: the referral itself.", "");
    static final Def REFERRAL_ID = new Def("RCV-1.3", "The referral has a referral id",
            "The ServiceRequest has an identifier in the referral-id system, so both sides can name the same referral.", "");
    static final Def TASK = new Def("RCV-1.4", "A Task tracks the referral and points at it",
            "The Bundle holds a Task whose focus is the ServiceRequest. The Task is what carries the referral's progress.", "");
    static final Def PATIENT = new Def("RCV-1.5", "The referral names its patient",
            "The ServiceRequest has a subject. The result says whether that Patient travels in the same Bundle.", "");

    static final Def MANIFEST = new Def("RCV-2.1", "It carries a list of its attachments (ARex manifest)",
            "The Bundle holds an ARex manifest with at least one content entry. An attachment can be an image or a document such as a PDF.", "F29");
    static final Def ENTRIES = new Def("RCV-2.2", "Every attachment entry is complete",
            "Each content entry says where the attachment is, what type it is, its size and its SHA-256 digest, and belongs to a manifest.",
            "arex-3, arex-4");
    static final Def EXPIRY = new Def("RCV-2.3", "The attachment list says when it expires, and has not expired",
            "The manifest carries a readable arex-expires instant that was still in the future when the referral arrived.",
            "arex-26, arex-30");
    static final Def REQUESTER = new Def("RCV-2.4", "The attachment list is addressed to this server",
            "The manifest names this server's organization as the one allowed to collect the attachments.", "arex-25");
    static final Def SIGNATURE = new Def("RCV-2.5", "The attachment list is signed",
            "A Provenance with a signature targets the manifest. This server does not verify signatures yet, so this is never a pass.",
            "arex-5, arex-8");

    static final Def DISCOVERY = new Def("RCV-3.1", "Your attachment server says how to sign in",
            "This server read the discovery document under your ARex base address.", "");
    static final Def TOKEN = new Def("RCV-3.2", "Your attachment server issued an access token",
            "This server signed a request with its own key and your token endpoint answered with an access token for the manifest.", "");
    static final Def PUBLISHED = new Def("RCV-3.3", "The attachment list can be read from your server",
            "The manifest is available at your server with status current.", "");
    static final Def OBJECTS = new Def("RCV-3.4", "Every attachment arrived and matches its checksum",
            "This server downloaded each attachment (image or document) and its bytes match the size and SHA-256 digest the manifest declared.", "arex-4");

    static final Def NOTICE = new Def("RCV-4.1", "It carries the notice to the dental plan",
            "UC07 only: the Bundle holds a Communication about the referral addressed to an organization (the plan).", "");

    static final Def CLOSED = new Def("RCV-5.1", "The referral's Task is completed and says how it ended",
            "The Task that tracks the referral has status completed and a business status.", "");
    static final Def SUMMARY = new Def("RCV-5.2", "It carries the treatment summary",
            "The Bundle holds a completed ClinicalImpression: the treating practice's report back to the referring practice.", "");
    static final Def DONE = new Def("RCV-5.3", "It says what was done",
            "The Bundle holds at least one completed Procedure based on the referral.", "");
    static final Def OUTPUTS = new Def("RCV-5.4", "The Task lists its results, and each one travels with it",
            "Task.output names the results of the referral, and each one is a resource in the Bundle.", "");
    static final Def COURTESY = new Def("RCV-5.5", "A courtesy note is kept apart from the clinical record",
            "A note from one clinician to another (a Communication addressed to a person) is not listed as a result of the referral or as part of the summary, so the receiving system does not file it as clinical documentation.", "");

    static final Def UNCHANGED = new Def("RCV-5.6", "The referral itself is left as the referring practice sent it",
            "The ServiceRequest in the Bundle is still active. The treating practice reports the end of the referral on the Task; only the referring practice, which created the referral, marks it completed or revoked (HL7 Clinical Order Workflows: a request is modified only by the party that created it).", "");

    static final Def VIA_HIE = new Def("RCV-6.1", "It came through the HIE",
            "This server's HIE seat took the Bundle from the sender and passed it on unchanged. The custody record says when.", "");
    static final Def HIE_PARTIES = new Def("RCV-6.2", "The HIE could tell who sent it and who it was for",
            "The referral's requester and performer each lead to an Organization in the Bundle.", "");

    private static final String G6 = "Through the HIE";
    private static final String G5 = "Closing the loop";
    private static final String G1 = "Referral delivery";
    private static final String G2 = "Attachment list";
    private static final String G3 = "Attachment retrieval";
    private static final String G4 = "Notice to the dental plan";

    private final org.ohia.facade.hie.HieStore hie;
    private final ReceiptStore store;
    private final ObjectMapper mapper;
    private final Clock clock;

    public ReceivingSuite(ReceiptStore store, ObjectMapper mapper, Clock clock, org.ohia.facade.hie.HieStore hie) {
        this.hie = hie;
        this.store = store;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** The suite as a list of tests, before any run. */
    public static List<Group> catalog() {
        return List.of(
                group("RCV-1", G1, List.of(STORED, REFERRAL, REFERRAL_ID, TASK, PATIENT)),
                group("RCV-2", G2, List.of(MANIFEST, ENTRIES, EXPIRY, REQUESTER, SIGNATURE)),
                group("RCV-3", G3, List.of(DISCOVERY, TOKEN, PUBLISHED, OBJECTS)),
                group("RCV-4", G4, List.of(NOTICE)),
                group("RCV-5", G5, List.of(CLOSED, SUMMARY, DONE, OUTPUTS, COURTESY, UNCHANGED)),
                group("RCV-6", G6, List.of(VIA_HIE, HIE_PARTIES)));
    }

    private static Group group(String id, String title, List<Def> defs) {
        return new Group(id, title, describe(id), defs.stream().map(d -> test(d, "", "")).toList());
    }

    private static String describe(String id) {
        return switch (id) {
            case "RCV-1" -> "You post a referral Bundle to this server. These tests look at what arrived.";
            case "RCV-2" -> "The referral points at its attachments (images and documents) through an ARex manifest. These tests look at that list as it travelled in the Bundle.";
            case "RCV-3" -> "This server then calls your server and collects each attachment. These tests follow that pull.";
            case "RCV-6" -> "UC03 travels through a health information exchange, not straight from sender to receiver. These tests apply only to a Bundle this server's HIE seat routed.";
            case "RCV-5" -> "When treatment is finished, the treating practice sends the result back. These tests apply only to a Bundle whose referral Task is completed.";
            default -> "UC07 also tells the patient's dental plan that a referral was made.";
        };
    }

    public Optional<SuiteRun> run(String receiptId) {
        return store.load(receiptId).map(this::run);
    }

    public SuiteRun run(Receipt r) {
        List<JsonNode> resources = resources(r.id());
        boolean hasPayload = resources != null;
        List<Group> groups = new ArrayList<>();
        groups.add(new Group("RCV-1", G1, describe("RCV-1"), delivery(r, resources)));
        if ("uc03".equals(r.useCase())) {
            String none = "This UC03 message has no attachments for this recipient, so there is nothing to collect.";
            groups.add(new Group("RCV-2", G2, describe("RCV-2"), List.of(MANIFEST, ENTRIES, EXPIRY, REQUESTER, SIGNATURE).stream().map(d -> test(d, SKIP, none)).toList()));
            groups.add(new Group("RCV-3", G3, describe("RCV-3"), List.of(DISCOVERY, TOKEN, PUBLISHED, OBJECTS).stream().map(d -> test(d, SKIP, none)).toList()));
        } else {
            groups.add(new Group("RCV-2", G2, describe("RCV-2"), manifest(r)));
            groups.add(new Group("RCV-3", G3, describe("RCV-3"), pull(r)));
        }
        hie.recent(200).stream().filter(x -> r.id().equals(x.receiptId())).findFirst().ifPresent(route -> groups.add(new Group("RCV-6", G6, describe("RCV-6"), List.of(
                test(VIA_HIE, PASS, route.hub() + " received it at " + route.receivedAt() + " and delivered it at " + route.forwardedAt(),
                        List.of("POST /hie/connie/fhir \u2192 delivered to " + route.deliveredTo())),
                test(HIE_PARTIES, route.sender() != null && route.recipient() != null ? PASS : FAIL,
                        "From " + (route.sender() == null ? "an unnamed sender" : route.sender()) + " to " + route.recipient())))));
        if ("uc07".equals(r.useCase())) {
            groups.add(new Group("RCV-4", G4, describe("RCV-4"), List.of(!hasPayload
                    ? test(NOTICE, SKIP, "This referral was received before the server kept payloads, so it cannot be looked at again.")
                    : notice(resources))));
        }
        if (hasPayload && isClosed(resources)) {
            groups.add(new Group("RCV-5", G5, describe("RCV-5"), closing(resources)));
        }
        List<String> notes = r.findings().stream()
                .map(f -> f.code() + (f.specRef() == null || f.specRef().isBlank() ? "" : " (" + f.specRef() + ")") + ": " + f.message()).toList();
        return new SuiteRun(ID, r.id(), r.useCase(), r.referralId(), r.sender(), r.receivedAt(), clock.instant(),
                SuiteRun.summarize(groups), groups, notes);
    }

    private List<Test> delivery(Receipt r, List<JsonNode> resources) {
        String noPayload = "This referral was received before the server kept payloads, so it cannot be looked at again.";
        List<Test> out = new ArrayList<>();
        out.add(test(STORED, r.accepted() ? PASS : FAIL, r.hapiEntries() + " entries stored"));
        JsonNode sr = resources == null ? null : first(resources, "ServiceRequest");
        out.add(resources == null ? test(REFERRAL, SKIP, noPayload)
                : test(REFERRAL, sr != null ? PASS : FAIL, sr != null ? "ServiceRequest/" + sr.path("id").asText("") : "No ServiceRequest in the Bundle."));
        out.add(test(REFERRAL_ID, r.referralId() != null && !r.referralId().isBlank() ? PASS : FAIL,
                r.referralId() != null && !r.referralId().isBlank() ? r.referralId() : "No identifier in the referral-id system on the ServiceRequest."));
        if (resources == null) {
            out.add(test(TASK, SKIP, noPayload));
            out.add(test(PATIENT, SKIP, noPayload));
            return out;
        }
        if (sr == null) {
            out.add(test(TASK, SKIP, "There is no referral request for a Task to point at."));
            out.add(test(PATIENT, SKIP, "There is no referral request."));
            return out;
        }
        String want = "ServiceRequest/" + sr.path("id").asText("");
        boolean anyTask = false;
        boolean points = false;
        for (JsonNode x : resources) {
            if ("Task".equals(x.path("resourceType").asText())) {
                anyTask = true;
                points = points || want.equals(tail(x.path("focus").path("reference").asText("")));
            }
        }
        out.add(test(TASK, points ? PASS : FAIL, points ? "Task.focus is " + want
                : anyTask ? "A Task is present but its focus is not " + want + "." : "No Task in the Bundle."));
        String subject = sr.path("subject").path("reference").asText("");
        if (subject.isBlank()) {
            out.add(test(PATIENT, FAIL, "ServiceRequest.subject has no reference."));
        } else {
            boolean inBundle = resources.stream().anyMatch(x -> "Patient".equals(x.path("resourceType").asText())
                    && ("Patient/" + x.path("id").asText("")).equals(tail(subject)));
            out.add(test(PATIENT, PASS, inBundle ? "The Patient travels in the same Bundle." : "The Patient is referenced but does not travel in this Bundle."));
        }
        return out;
    }

    private List<Test> manifest(Receipt r) {
        List<Test> out = new ArrayList<>();
        boolean present = r.manifestId() != null && !r.manifestId().isBlank() && !has(r, "NO_AREX_MANIFEST");
        out.add(test(MANIFEST, present ? PASS : FAIL, present ? r.manifestId() : messages(r, "NO_AREX_MANIFEST", "No ARex manifest with content entries.")));
        if (!present) {
            String why = "There is no attachment list to look at.";
            out.add(test(ENTRIES, SKIP, why));
            out.add(test(EXPIRY, SKIP, why));
            out.add(test(REQUESTER, SKIP, why));
            out.add(test(SIGNATURE, SKIP, why));
            return out;
        }
        boolean entriesBad = has(r, "ENTRY_INCOMPLETE") || has(r, "ENTRY_NOT_IN_A_MANIFEST");
        out.add(test(ENTRIES, entriesBad ? FAIL : PASS, entriesBad ? messages(r, "ENTRY_INCOMPLETE", "") + messages(r, "ENTRY_NOT_IN_A_MANIFEST", "")
                : r.objects().size() + " attachment entries"));
        boolean expiryBad = has(r, "MANIFEST_EXPIRY_MISSING") || has(r, "MANIFEST_EXPIRY_UNREADABLE") || has(r, "MANIFEST_EXPIRED_PER_PAYLOAD");
        boolean sampleDate = has(r, SampleLoader.FINDING) && !has(r, "MANIFEST_EXPIRY_MISSING") && !has(r, "MANIFEST_EXPIRY_UNREADABLE");
        out.add(expiryBad && sampleDate ? test(EXPIRY, SKIP, "This is the server's own sample: its image list carries the fixed date of the prepared data.")
                : test(EXPIRY, expiryBad ? FAIL : PASS, expiryBad ? messages(r, "MANIFEST_EXPIRY_MISSING", "") + messages(r, "MANIFEST_EXPIRY_UNREADABLE", "")
                + messages(r, "MANIFEST_EXPIRED_PER_PAYLOAD", "") : ""));
        // The server's own samples are addressed to the practices of the story, not to whichever one this server plays.
        out.add(test(REQUESTER, !has(r, "REQUESTING_ORG_MISMATCH") ? PASS : has(r, SampleLoader.FINDING) ? SKIP : FAIL,
                messages(r, "REQUESTING_ORG_MISMATCH", "")));
        out.add(test(SIGNATURE, SKIP, messages(r, "SIGNATURE_PLACEHOLDER", "") + messages(r, "SIGNATURE_NOT_VERIFIED", "")));
        return out;
    }

    private List<Test> pull(Receipt r) {
        List<Def> defs = List.of(DISCOVERY, TOKEN, PUBLISHED, OBJECTS);
        if (has(r, SampleLoader.FINDING)) {
            return defs.stream().map(d -> test(d, SKIP, "This is the server's own sample, copied in by an organizer. No sender was called.")).toList();
        }
        if (r.objects().isEmpty() && r.steps().isEmpty() && !Receipt.PENDING.equals(r.state())) {
            return defs.stream().map(d -> test(d, SKIP, "There was nothing to collect.")).toList();
        }
        if (Receipt.PENDING.equals(r.state())) {
            return defs.stream().map(d -> test(d, WAIT, "The pull is still running. Run the tests again in a moment.")).toList();
        }
        List<Test> out = new ArrayList<>();
        boolean broken = false;
        String stopped = r.stoppedBecause() == null ? "" : r.stoppedBecause();
        for (Object[] step : new Object[][] {{DISCOVERY, "discovery"}, {TOKEN, "token"}, {PUBLISHED, "published-manifest"}}) {
            Def def = (Def) step[0];
            ArexClient.Step s = r.steps().stream().filter(x -> x.name().equals(step[1])).findFirst().orElse(null);
            List<String> evidence = s == null ? List.of() : List.of(s.name() + ": " + (s.ok() ? "ok" : "failed") + " " + nz(s.detail()));
            if (s == null) {
                out.add(test(def, broken ? SKIP : FAIL, broken ? "Not reached: an earlier step failed."
                        : stopped.isBlank() ? "This step was not recorded (pull state: " + r.state() + ")." : stopped, evidence));
                broken = true;
            } else if (s.ok()) {
                out.add(test(def, PASS, nz(s.detail()), evidence));
            } else {
                out.add(test(def, FAIL, nz(s.detail()), evidence));
                broken = true;
            }
        }
        long saved = r.objects().stream().filter(o -> "saved".equals(o.status())).count();
        List<String> evidence = r.objects().stream().map(o -> nz(o.entryId()) + ": " + o.status() + (o.kind() == null ? "" : ", " + o.kind()) + ", " + o.bytes() + " bytes"
                + (o.sha256() != null && o.sha256().equals(o.declaredSha256()) ? ", digest matches" : "")).toList();
        boolean allIn = !r.objects().isEmpty() && saved == r.objects().size();
        out.add(test(OBJECTS, allIn ? PASS : broken && saved == 0 ? SKIP : FAIL,
                saved + " of " + r.objects().size() + " attachments" + (allIn || stopped.isBlank() ? "" : ". " + stopped), evidence));
        return out;
    }

    private static Test notice(List<JsonNode> resources) {
        List<PayerNotifications.Notification> found = PayerNotifications.find(resources);
        return test(NOTICE, found.isEmpty() ? FAIL : PASS, found.isEmpty()
                ? "No Communication based on the referral and addressed to an organization."
                : "Communication/" + found.get(0).communicationId() + " to " + nz(found.get(0).recipient()));
    }

    /** A Bundle reports a finished referral when the Task that points at its ServiceRequest is completed. */
    static boolean isClosed(List<JsonNode> resources) {
        JsonNode sr = first(resources, "ServiceRequest");
        JsonNode task = sr == null ? null : referralTask(resources, sr);
        return task != null && "completed".equals(task.path("status").asText());
    }

    private static JsonNode referralTask(List<JsonNode> resources, JsonNode sr) {
        String want = "ServiceRequest/" + sr.path("id").asText("");
        return resources.stream().filter(x -> "Task".equals(x.path("resourceType").asText())
                && want.equals(tail(x.path("focus").path("reference").asText(""))) && "ServiceRequest".equals(focusType(x))).findFirst().orElse(null);
    }

    private static String focusType(JsonNode task) {
        return tail(task.path("focus").path("reference").asText("")).split("/")[0];
    }

    static List<Test> closing(List<JsonNode> resources) {
        JsonNode sr = first(resources, "ServiceRequest");
        JsonNode task = referralTask(resources, sr);
        String referral = "ServiceRequest/" + sr.path("id").asText("");
        List<Test> out = new ArrayList<>();
        String how = task.path("businessStatus").path("coding").path(0).path("code").asText(task.path("businessStatus").path("text").asText(""));
        out.add(test(CLOSED, how.isBlank() ? FAIL : PASS, how.isBlank() ? "Task.status is completed but there is no businessStatus." : "completed, " + how));

        JsonNode summary = resources.stream().filter(x -> "ClinicalImpression".equals(x.path("resourceType").asText())).findFirst().orElse(null);
        out.add(test(SUMMARY, summary != null && "completed".equals(summary.path("status").asText()) ? PASS : FAIL,
                summary == null ? "No ClinicalImpression in the Bundle." : "ClinicalImpression/" + summary.path("id").asText("") + ", status " + summary.path("status").asText("?")));

        List<String> procedures = new ArrayList<>();
        for (JsonNode x : resources) {
            if ("Procedure".equals(x.path("resourceType").asText()) && "completed".equals(x.path("status").asText())) {
                for (JsonNode b : x.path("basedOn")) {
                    if (referral.equals(tail(b.path("reference").asText("")))) {
                        procedures.add("Procedure/" + x.path("id").asText(""));
                    }
                }
            }
        }
        out.add(test(DONE, procedures.isEmpty() ? FAIL : PASS, procedures.isEmpty() ? "No completed Procedure is based on " + referral + "."
                : procedures.size() + " completed procedure(s)", procedures));

        java.util.Set<String> present = new java.util.HashSet<>();
        resources.forEach(x -> present.add(x.path("resourceType").asText("") + "/" + x.path("id").asText("")));
        List<String> outputs = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (JsonNode o : task.path("output")) {
            String ref = tail(o.path("valueReference").path("reference").asText(""));
            outputs.add(o.path("type").path("text").asText("(unnamed)") + ": " + ref);
            if (!present.contains(ref)) {
                missing.add(ref);
            }
        }
        out.add(test(OUTPUTS, !outputs.isEmpty() && missing.isEmpty() ? PASS : FAIL, outputs.isEmpty() ? "Task.output is empty."
                : missing.isEmpty() ? outputs.size() + " result(s) listed" : "Not in the Bundle: " + String.join(", ", missing), outputs));

        List<String> notes = new ArrayList<>();
        for (JsonNode x : resources) {
            if (!"Communication".equals(x.path("resourceType").asText())) {
                continue;
            }
            boolean toPerson = false;
            for (JsonNode rcp : x.path("recipient")) {
                String type = tail(rcp.path("reference").asText("")).split("/")[0];
                toPerson = toPerson || "Practitioner".equals(type) || "PractitionerRole".equals(type);
            }
            if (toPerson) {
                notes.add("Communication/" + x.path("id").asText(""));
            }
        }
        if (notes.isEmpty()) {
            out.add(test(COURTESY, SKIP, "There is no note from one clinician to another in this Bundle."));
        } else {
            String clinical = task.path("output").toString() + (summary == null ? "" : summary.toString());
            List<String> mixed = notes.stream().filter(n -> clinical.contains("\"" + n + "\"")).toList();
            out.add(test(COURTESY, mixed.isEmpty() ? PASS : FAIL, mixed.isEmpty() ? notes.size() + " note(s), none listed as a result or in the summary"
                    : "Listed among the clinical results: " + String.join(", ", mixed), notes));
        }
        String referralStatus = sr.path("status").asText("");
        out.add(test(UNCHANGED, "active".equals(referralStatus) ? PASS : FAIL, "active".equals(referralStatus)
                ? referral + " is still active: the treating practice has not changed it."
                : referral + " arrived with status " + (referralStatus.isBlank() ? "(none)" : referralStatus)
                        + ". The treating practice reports on the Task and leaves the referral as it received it; the referring practice completes its own referral."));
        return out;
    }

    private List<JsonNode> resources(String receiptId) {
        byte[] payload = store.payload(receiptId).orElse(null);
        if (payload == null) {
            return null;
        }
        try {
            List<JsonNode> out = new ArrayList<>();
            for (JsonNode e : mapper.readTree(payload).path("entry")) {
                if (e.path("resource").isObject()) {
                    out.add(e.get("resource"));
                }
            }
            return out;
        } catch (IOException e) {
            return null;
        }
    }

    private static JsonNode first(List<JsonNode> resources, String type) {
        return resources.stream().filter(x -> type.equals(x.path("resourceType").asText())).findFirst().orElse(null);
    }

    /** "ServiceRequest/abc" from a relative or absolute reference. */
    private static String tail(String reference) {
        String[] parts = reference.split("/");
        return parts.length >= 2 ? parts[parts.length - 2] + "/" + parts[parts.length - 1] : reference;
    }

    private static boolean has(Receipt r, String code) {
        return r.findings().stream().anyMatch(f -> code.equals(f.code()));
    }

    private static String messages(Receipt r, String code, String otherwise) {
        StringBuilder b = new StringBuilder();
        for (ArexClient.Finding f : r.findings()) {
            if (code.equals(f.code())) {
                b.append(b.length() == 0 ? "" : " ").append(f.message());
            }
        }
        return b.length() == 0 ? otherwise : b + " ";
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}

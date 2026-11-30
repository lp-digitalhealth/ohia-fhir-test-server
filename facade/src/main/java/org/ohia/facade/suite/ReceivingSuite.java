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

    static final Def MANIFEST = new Def("RCV-2.1", "It carries an image list (ARex manifest)",
            "The Bundle holds an ARex manifest with at least one content entry, so there is something to collect.", "F29");
    static final Def ENTRIES = new Def("RCV-2.2", "Every image entry is complete",
            "Each content entry says where the image is, what type it is, its size and its SHA-256 digest, and belongs to a manifest.",
            "arex-3, arex-4");
    static final Def EXPIRY = new Def("RCV-2.3", "The image list says when it expires, and has not expired",
            "The manifest carries a readable arex-expires instant that was still in the future when the referral arrived.",
            "arex-26, arex-30");
    static final Def REQUESTER = new Def("RCV-2.4", "The image list is addressed to this server",
            "The manifest names this server's organization as the one allowed to collect the images.", "arex-25");
    static final Def SIGNATURE = new Def("RCV-2.5", "The image list is signed",
            "A Provenance with a signature targets the manifest. This server does not verify signatures yet, so this is never a pass.",
            "arex-5, arex-8");

    static final Def DISCOVERY = new Def("RCV-3.1", "Your image server says how to sign in",
            "This server read the discovery document under your ARex base address.", "");
    static final Def TOKEN = new Def("RCV-3.2", "Your image server issued an access token",
            "This server signed a request with its own key and your token endpoint answered with an access token for the manifest.", "");
    static final Def PUBLISHED = new Def("RCV-3.3", "The image list can be read from your server",
            "The manifest is available at your server with status current.", "");
    static final Def OBJECTS = new Def("RCV-3.4", "Every image arrived and matches its checksum",
            "This server downloaded each image and its bytes match the size and SHA-256 digest the manifest declared.", "arex-4");

    static final Def NOTICE = new Def("RCV-4.1", "It carries the notice to the dental plan",
            "UC07 only: the Bundle holds a Communication about the referral addressed to an organization (the plan).", "");

    private static final String G1 = "Referral delivery";
    private static final String G2 = "Image list";
    private static final String G3 = "Image retrieval";
    private static final String G4 = "Notice to the dental plan";

    private final ReceiptStore store;
    private final ObjectMapper mapper;
    private final Clock clock;

    public ReceivingSuite(ReceiptStore store, ObjectMapper mapper, Clock clock) {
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
                group("RCV-4", G4, List.of(NOTICE)));
    }

    private static Group group(String id, String title, List<Def> defs) {
        return new Group(id, title, describe(id), defs.stream().map(d -> test(d, "", "")).toList());
    }

    private static String describe(String id) {
        return switch (id) {
            case "RCV-1" -> "You post a referral Bundle to this server. These tests look at what arrived.";
            case "RCV-2" -> "The referral points at its images through an ARex manifest. These tests look at that list as it travelled in the Bundle.";
            case "RCV-3" -> "This server then calls your image server and collects each image. These tests follow that pull.";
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
        groups.add(new Group("RCV-2", G2, describe("RCV-2"), manifest(r)));
        groups.add(new Group("RCV-3", G3, describe("RCV-3"), pull(r)));
        if ("uc07".equals(r.useCase())) {
            groups.add(new Group("RCV-4", G4, describe("RCV-4"), List.of(!hasPayload
                    ? test(NOTICE, SKIP, "This referral was received before the server kept payloads, so it cannot be looked at again.")
                    : notice(resources))));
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
            String why = "There is no image list to look at.";
            out.add(test(ENTRIES, SKIP, why));
            out.add(test(EXPIRY, SKIP, why));
            out.add(test(REQUESTER, SKIP, why));
            out.add(test(SIGNATURE, SKIP, why));
            return out;
        }
        boolean entriesBad = has(r, "ENTRY_INCOMPLETE") || has(r, "ENTRY_NOT_IN_A_MANIFEST");
        out.add(test(ENTRIES, entriesBad ? FAIL : PASS, entriesBad ? messages(r, "ENTRY_INCOMPLETE", "") + messages(r, "ENTRY_NOT_IN_A_MANIFEST", "")
                : r.objects().size() + " image entries"));
        boolean expiryBad = has(r, "MANIFEST_EXPIRY_MISSING") || has(r, "MANIFEST_EXPIRY_UNREADABLE") || has(r, "MANIFEST_EXPIRED_PER_PAYLOAD");
        boolean sampleDate = has(r, SampleLoader.FINDING) && !has(r, "MANIFEST_EXPIRY_MISSING") && !has(r, "MANIFEST_EXPIRY_UNREADABLE");
        out.add(expiryBad && sampleDate ? test(EXPIRY, SKIP, "This is the server's own sample: its image list carries the fixed date of the prepared data.")
                : test(EXPIRY, expiryBad ? FAIL : PASS, expiryBad ? messages(r, "MANIFEST_EXPIRY_MISSING", "") + messages(r, "MANIFEST_EXPIRY_UNREADABLE", "")
                + messages(r, "MANIFEST_EXPIRED_PER_PAYLOAD", "") : ""));
        out.add(test(REQUESTER, has(r, "REQUESTING_ORG_MISMATCH") ? FAIL : PASS, messages(r, "REQUESTING_ORG_MISMATCH", "")));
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
        List<String> evidence = r.objects().stream().map(o -> nz(o.entryId()) + ": " + o.status() + ", " + o.bytes() + " bytes"
                + (o.sha256() != null && o.sha256().equals(o.declaredSha256()) ? ", digest matches" : "")).toList();
        boolean allIn = !r.objects().isEmpty() && saved == r.objects().size();
        out.add(test(OBJECTS, allIn ? PASS : broken && saved == 0 ? SKIP : FAIL,
                saved + " of " + r.objects().size() + " images" + (allIn || stopped.isBlank() ? "" : ". " + stopped), evidence));
        return out;
    }

    private static Test notice(List<JsonNode> resources) {
        List<PayerNotifications.Notification> found = PayerNotifications.find(resources);
        return test(NOTICE, found.isEmpty() ? FAIL : PASS, found.isEmpty()
                ? "No Communication based on the referral and addressed to an organization."
                : "Communication/" + found.get(0).communicationId() + " to " + nz(found.get(0).recipient()));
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

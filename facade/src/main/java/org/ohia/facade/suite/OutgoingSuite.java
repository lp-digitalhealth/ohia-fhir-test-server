package org.ohia.facade.suite;

import static org.ohia.facade.suite.SuiteRun.FAIL;
import static org.ohia.facade.suite.SuiteRun.PASS;
import static org.ohia.facade.suite.SuiteRun.SKIP;
import static org.ohia.facade.suite.SuiteRun.test;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.ohia.facade.receive.PayerNotifications;
import org.ohia.facade.suite.SuiteRun.Def;
import org.ohia.facade.suite.SuiteRun.Group;
import org.ohia.facade.suite.SuiteRun.Test;

/**
 * "Troubleshoot before sending": the referral Bundle this server WOULD send, looked at piece by piece, with nothing
 * sent. Structural only: it does not validate a resource against a profile.
 */
public final class OutgoingSuite {

    public static final String ID = "outgoing";

    private static final String ARex = "http://fhir.onyxhealth.io/us/arex/StructureDefinition/";
    private static final String REFERRAL_ID_SYSTEM = "urn:ohia:referral-id";

    static final Def TRANSACTION = new Def("OUT-1.1", "The package is a transaction Bundle",
            "The referral travels as one FHIR Bundle of type transaction, so the receiver stores all of it or none of it.", "");
    static final Def ENTRIES = new Def("OUT-1.2", "Every entry says what it is and where it goes",
            "Each entry has a resource with a type and an id, and a request with a method and an address.", "");
    static final Def UNIQUE = new Def("OUT-1.3", "No record appears twice",
            "No two entries carry the same resource type and id.", "");
    static final Def RESOLVE = new Def("OUT-1.4", "Every record it points at travels with it",
            "Each reference of the form Type/id points at a resource in the same Bundle, so the receiver is not left with a pointer to nothing.", "");

    static final Def REFERRAL = new Def("OUT-2.1", "It carries the referral request",
            "The Bundle holds a ServiceRequest: the referral itself.", "");
    static final Def REFERRAL_ID = new Def("OUT-2.2", "The referral has a referral id",
            "The ServiceRequest has an identifier in the referral-id system, so both practices can name the same referral.", "");
    static final Def TASK = new Def("OUT-2.3", "A Task tracks the referral",
            "The Bundle holds a Task whose focus is the ServiceRequest. The Task carries the referral's progress.", "");
    static final Def PATIENT = new Def("OUT-2.4", "The patient's record travels with it",
            "The ServiceRequest names its patient, and that Patient is in the Bundle.", "");
    static final Def PARTIES = new Def("OUT-2.5", "It says who is referring and who is asked",
            "The ServiceRequest names a requester and at least one performer, so the receiving practice knows who sent it and who it is for.", "");

    static final Def MANIFEST = new Def("OUT-3.1", "It carries an image list",
            "The Bundle holds an ARex manifest and at least one image entry.", "");
    static final Def IMAGES = new Def("OUT-3.2", "Every image entry is complete",
            "Each image entry gives an address, a content type, a size and a SHA-256 digest.", "arex-3, arex-4");
    static final Def ADDRESS = new Def("OUT-3.3", "The images are offered from this server",
            "Each image address points at this server's image endpoint, where the receiver collects it.", "");
    static final Def EXPIRY = new Def("OUT-3.4", "The image list has a future expiry",
            "The manifest carries an arex-expires instant that has not passed.", "arex-26, arex-30");

    static final Def NOTICE = new Def("OUT-4.1", "It carries the notice to the dental plan",
            "UC07 only: the Bundle holds a Communication about the referral addressed to an organization (the plan).", "");

    private OutgoingSuite() {
    }

    public static SuiteRun run(String useCase, String referralId, JsonNode bundle, String publicBaseUrl, Instant now) {
        List<JsonNode> resources = new ArrayList<>();
        for (JsonNode e : bundle.path("entry")) {
            if (e.path("resource").isObject()) {
                resources.add(e.get("resource"));
            }
        }
        List<Group> groups = new ArrayList<>();
        groups.add(new Group("OUT-1", "The package", "The referral is sent as one FHIR Bundle. These checks look at the Bundle as a whole.",
                bundleTests(bundle, resources)));
        groups.add(new Group("OUT-2", "The referral", "What a receiving practice needs in order to see a referral request at all.", referral(resources)));
        groups.add(new Group("OUT-3", "The images", "Images do not travel inside the referral. It carries a list that says where to collect each one.",
                "uc03".equals(useCase) ? List.of(MANIFEST, IMAGES, ADDRESS, EXPIRY).stream().map(d -> test(d, SKIP, "UC03 carries no images.")).toList()
                        : images(resources, publicBaseUrl, now)));
        if ("uc07".equals(useCase)) {
            boolean found = !PayerNotifications.find(resources).isEmpty();
            groups.add(new Group("OUT-4", "Notice to the dental plan", "UC07 also tells the patient's dental plan that a referral was made.",
                    List.of(test(NOTICE, found ? PASS : FAIL, found ? "" : "No Communication based on the referral and addressed to an organization."))));
        }
        return new SuiteRun(ID, "preview", useCase, referralId, "Not sent", now, now, SuiteRun.summarize(groups), groups,
                List.of("Nothing was sent. This is the referral exactly as it would leave this server, apart from its ids, which are made new for every send."));
    }

    private static List<Test> bundleTests(JsonNode bundle, List<JsonNode> resources) {
        List<Test> out = new ArrayList<>();
        boolean tx = "Bundle".equals(bundle.path("resourceType").asText()) && "transaction".equals(bundle.path("type").asText());
        out.add(test(TRANSACTION, tx ? PASS : FAIL, tx ? bundle.path("entry").size() + " entries" : "resourceType " + bundle.path("resourceType").asText("?")
                + ", type " + bundle.path("type").asText("?")));
        List<String> bad = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<String> twice = new ArrayList<>();
        int i = 0;
        for (JsonNode e : bundle.path("entry")) {
            JsonNode r = e.path("resource");
            String key = r.path("resourceType").asText("") + "/" + r.path("id").asText("");
            if (r.path("resourceType").asText("").isBlank() || r.path("id").asText("").isBlank()
                    || e.path("request").path("method").asText("").isBlank() || e.path("request").path("url").asText("").isBlank()) {
                bad.add("entry " + i + (key.length() > 1 ? " (" + key + ")" : ""));
            } else if (!seen.add(key)) {
                twice.add(key);
            }
            i++;
        }
        out.add(test(ENTRIES, bad.isEmpty() ? PASS : FAIL, bad.isEmpty() ? "" : bad.size() + " incomplete", bad));
        out.add(test(UNIQUE, twice.isEmpty() ? PASS : FAIL, twice.isEmpty() ? "" : twice.size() + " repeated", twice));
        List<String> dangling = new ArrayList<>();
        for (JsonNode r : resources) {
            collectDangling(r, r.path("resourceType").asText("") + "/" + r.path("id").asText(""), seen, dangling);
        }
        out.add(test(RESOLVE, dangling.isEmpty() ? PASS : FAIL, dangling.isEmpty() ? "" : dangling.size() + " reference(s) point outside the Bundle", dangling));
        return out;
    }

    /** Relative references only (Type/id). Absolute addresses, urn: ids and contained (#) references are left alone. */
    private static void collectDangling(JsonNode node, String owner, Set<String> present, List<String> out) {
        if (node.isObject()) {
            JsonNode ref = node.get("reference");
            if (ref != null && ref.isTextual() && ref.asText().matches("[A-Z][A-Za-z]+/[A-Za-z0-9\\-.]{1,64}") && !present.contains(ref.asText())
                    && out.size() < 50) {
                out.add(owner + " points at " + ref.asText());
            }
            for (Iterator<JsonNode> it = node.elements(); it.hasNext();) {
                collectDangling(it.next(), owner, present, out);
            }
        } else if (node.isArray()) {
            for (JsonNode n : node) {
                collectDangling(n, owner, present, out);
            }
        }
    }

    private static List<Test> referral(List<JsonNode> resources) {
        List<Test> out = new ArrayList<>();
        JsonNode sr = resources.stream().filter(x -> "ServiceRequest".equals(x.path("resourceType").asText())).findFirst().orElse(null);
        out.add(test(REFERRAL, sr != null ? PASS : FAIL, sr != null ? "ServiceRequest/" + sr.path("id").asText("") : "No ServiceRequest in the Bundle."));
        if (sr == null) {
            for (Def d : List.of(REFERRAL_ID, TASK, PATIENT, PARTIES)) {
                out.add(test(d, SKIP, "There is no referral request."));
            }
            return out;
        }
        String id = null;
        for (JsonNode x : sr.path("identifier")) {
            if (REFERRAL_ID_SYSTEM.equals(x.path("system").asText())) {
                id = x.path("value").asText(null);
            }
        }
        out.add(test(REFERRAL_ID, id != null && !id.isBlank() ? PASS : FAIL, id != null && !id.isBlank() ? id : "No identifier in the referral-id system."));
        String want = "ServiceRequest/" + sr.path("id").asText("");
        boolean points = resources.stream().anyMatch(x -> "Task".equals(x.path("resourceType").asText()) && want.equals(x.path("focus").path("reference").asText()));
        out.add(test(TASK, points ? PASS : FAIL, points ? "Task.focus is " + want : "No Task whose focus is " + want + "."));
        String subject = sr.path("subject").path("reference").asText("");
        boolean inBundle = resources.stream().anyMatch(x -> "Patient".equals(x.path("resourceType").asText()) && ("Patient/" + x.path("id").asText("")).equals(subject));
        out.add(test(PATIENT, inBundle ? PASS : FAIL, inBundle ? subject : subject.isBlank() ? "ServiceRequest.subject has no reference." : subject + " is not in the Bundle."));
        boolean requester = !sr.path("requester").path("reference").asText("").isBlank();
        boolean performer = sr.path("performer").isArray() && sr.path("performer").size() > 0;
        out.add(test(PARTIES, requester && performer ? PASS : FAIL, requester && performer ? ""
                : (requester ? "" : "No requester. ") + (performer ? "" : "No performer.")));
        return out;
    }

    private static List<Test> images(List<JsonNode> resources, String publicBaseUrl, Instant now) {
        JsonNode manifest = resources.stream().filter(r -> hasProfile(r, "arex-manifest")).findFirst().orElse(null);
        List<JsonNode> entries = resources.stream().filter(r -> hasProfile(r, "arex-content-entry")).toList();
        List<Test> out = new ArrayList<>();
        boolean present = manifest != null && !entries.isEmpty();
        out.add(test(MANIFEST, present ? PASS : FAIL, present ? "List/" + manifest.path("id").asText("") + ", " + entries.size() + " image(s)"
                : "No ARex manifest with image entries."));
        if (!present) {
            for (Def d : List.of(IMAGES, ADDRESS, EXPIRY)) {
                out.add(test(d, SKIP, "There is no image list."));
            }
            return out;
        }
        List<String> incomplete = new ArrayList<>();
        List<String> elsewhere = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (JsonNode e : entries) {
            JsonNode a = e.path("content").path(0).path("attachment");
            String sha = "";
            for (JsonNode ext : a.path("extension")) {
                if ((ARex + "arex-digest").equals(ext.path("url").asText())) {
                    for (JsonNode part : ext.path("extension")) {
                        if ("value".equals(part.path("url").asText())) {
                            sha = part.path("valueString").asText("");
                        }
                    }
                }
            }
            String name = e.path("id").asText("");
            String url = a.path("url").asText("");
            if (url.isBlank() || a.path("contentType").asText("").isBlank() || a.path("size").asLong(0) <= 0 || sha.isBlank()) {
                incomplete.add(name);
            }
            if (!url.startsWith(publicBaseUrl + "/arex/Binary/")) {
                elsewhere.add(name + ": " + url);
            }
            seen.add(name + ": " + a.path("contentType").asText("?") + ", " + a.path("size").asLong(0) + " bytes");
        }
        out.add(test(IMAGES, incomplete.isEmpty() ? PASS : FAIL, incomplete.isEmpty() ? entries.size() + " of " + entries.size() : "Incomplete: " + String.join(", ", incomplete), seen));
        out.add(test(ADDRESS, elsewhere.isEmpty() ? PASS : FAIL, elsewhere.isEmpty() ? publicBaseUrl + "/arex/Binary/…" : elsewhere.size() + " point elsewhere", elsewhere));
        String expires = null;
        for (JsonNode ext : manifest.path("extension")) {
            if ((ARex + "arex-expires").equals(ext.path("url").asText())) {
                expires = ext.path("valueInstant").asText(null);
            }
        }
        if (expires == null) {
            out.add(test(EXPIRY, FAIL, "The manifest declares no arex-expires."));
        } else {
            try {
                boolean future = Instant.parse(expires).isAfter(now);
                out.add(test(EXPIRY, future ? PASS : FAIL, future ? "Collectable until " + expires : "Expired at " + expires));
            } catch (DateTimeParseException e) {
                out.add(test(EXPIRY, FAIL, "arex-expires is not a valid instant: " + expires));
            }
        }
        return out;
    }

    private static boolean hasProfile(JsonNode resource, String name) {
        for (JsonNode p : resource.path("meta").path("profile")) {
            if (p.asText().equals(ARex + name)) {
                return true;
            }
        }
        return false;
    }
}

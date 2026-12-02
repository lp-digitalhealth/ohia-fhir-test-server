package org.ohia.facade.suite;

import static org.ohia.facade.suite.SuiteRun.FAIL;
import static org.ohia.facade.suite.SuiteRun.PASS;
import static org.ohia.facade.suite.SuiteRun.SKIP;
import static org.ohia.facade.suite.SuiteRun.WAIT;
import static org.ohia.facade.suite.SuiteRun.test;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.ohia.facade.send.DeliveryLog;
import org.ohia.facade.send.ManifestRecord;
import org.ohia.facade.send.ManifestStore;
import org.ohia.facade.send.PerSendCopier;
import org.ohia.facade.send.SendRecord;
import org.ohia.facade.suite.SuiteRun.Def;
import org.ohia.facade.suite.SuiteRun.Group;
import org.ohia.facade.suite.SuiteRun.Test;
import org.springframework.stereotype.Component;

/**
 * "We send to you": one referral this server sent, judged from the delivery log and from what the recipient then asked
 * this server's image endpoints for. The recipient pulls in its own time, so a run can say "waiting" and a later run
 * can say more.
 */
@Component
public class SendingSuite {

    public static final String ID = "sending";

    static final Def BUILT = new Def("SND-1.1", "The referral was built for this recipient",
            "This server made a fresh copy of the prepared synthetic referral, with its own referral id and its own image list, for this one send.", "");
    static final Def REACHED = new Def("SND-1.2", "Your server could be reached",
            "This server connected to the address the referral was sent to and got an HTTP answer.", "");
    static final Def ACCEPTED = new Def("SND-1.3", "Your server accepted the referral",
            "Your server answered the posted Bundle with a 2xx status.", "");

    static final Def TOKEN = new Def("SND-2.1", "You asked for an access token and got one",
            "Your system signed a token request with the key you registered and named the image list of this referral.", "");
    static final Def MANIFEST = new Def("SND-2.2", "You read the attachment list from this server (optional)",
            "The image list also travels inside the referral, so reading it again from this server is optional.", "");
    static final Def OBJECTS = new Def("SND-2.3", "You collected every attachment",
            "Your system downloaded each attachment of this referral from this server with its access token.", "");

    private static final String G1 = "Referral delivery";
    private static final String G2 = "Attachment retrieval";

    private final DeliveryLog sends;
    private final ManifestStore manifests;
    private final PullLog pulls;
    private final Clock clock;

    public SendingSuite(DeliveryLog sends, ManifestStore manifests, PullLog pulls, Clock clock) {
        this.sends = sends;
        this.manifests = manifests;
        this.pulls = pulls;
        this.clock = clock;
    }

    public static List<Group> catalog() {
        return List.of(
                new Group("SND-1", G1, describe("SND-1"), List.of(test(BUILT, "", ""), test(REACHED, "", ""), test(ACCEPTED, "", ""))),
                new Group("SND-2", G2, describe("SND-2"), List.of(test(TOKEN, "", ""), test(MANIFEST, "", ""), test(OBJECTS, "", ""))));
    }

    private static String describe(String id) {
        return "SND-1".equals(id) ? "This server posts a referral Bundle to your FHIR address. These tests look at how your server answered."
                : "Your system then collects the referral's images from this server over ARex. These tests look at the requests it made.";
    }

    public Optional<SuiteRun> run(String sendId) {
        return sends.find(sendId).map(s -> run(s, pulls.all()));
    }

    public SuiteRun run(SendRecord s, List<PullLog.Event> allPulls) {
        Optional<ManifestRecord> manifest = s.manifestId() == null ? Optional.empty() : manifests.load(s.manifestId());
        List<Group> groups = List.of(new Group("SND-1", G1, describe("SND-1"), delivery(s)),
                new Group("SND-2", G2, describe("SND-2"), retrieval(s, manifest.orElse(null), allPulls)));
        List<String> notes = new ArrayList<>();
        manifest.filter(ManifestRecord::retracted).ifPresent(m -> notes.add("The image list of this referral was withdrawn by an organizer."));
        return new SuiteRun(ID, s.sendId(), s.useCase() == null || s.useCase().isBlank() ? "uc07" : s.useCase(), s.referralId(),
                s.clientId() + " at " + s.targetBaseUrl(), s.at(), clock.instant(), SuiteRun.summarize(groups), groups, notes);
    }

    private static List<Test> delivery(SendRecord s) {
        boolean reached = s.targetStatus() > 0;
        boolean delivered = "delivered".equals(s.outcome());
        String posted = "POST " + s.targetBaseUrl() + " → " + (reached ? "HTTP " + s.targetStatus() : "no answer") + " in " + s.millis() + " ms";
        List<Test> out = new ArrayList<>();
        out.add("uc03".equals(s.useCase()) ? test(BUILT, SKIP, "UC03 is sent as published, with its own referral id " + nz(s.referralId()) + "; no per-send copy is made.")
                : test(BUILT, PASS, "Referral " + nz(s.referralId()) + ", image list " + nz(s.manifestId())));
        out.add(test(REACHED, reached ? PASS : FAIL, reached ? "" : nz(s.error()), List.of(posted)));
        out.add(!reached ? test(ACCEPTED, SKIP, "Your server was not reached.")
                : test(ACCEPTED, delivered ? PASS : FAIL, "HTTP " + s.targetStatus()
                        + (delivered || s.targetResponseExcerpt() == null ? "" : ". Your server said: " + s.targetResponseExcerpt()), List.of(posted)));
        return out;
    }

    private List<Test> retrieval(SendRecord s, ManifestRecord m, List<PullLog.Event> allPulls) {
        if (!"delivered".equals(s.outcome())) {
            String why = "The referral was not delivered, so there was nothing for your system to collect.";
            return List.of(test(TOKEN, SKIP, why), test(MANIFEST, SKIP, why), test(OBJECTS, SKIP, why));
        }
        if (m == null) {
            String why = "uc03".equals(s.useCase()) ? "UC03 carries no images, so there is nothing to collect."
                    : "This server no longer holds the image list of this send.";
            return List.of(test(TOKEN, SKIP, why), test(MANIFEST, SKIP, why), test(OBJECTS, SKIP, why));
        }
        Instant now = clock.instant();
        boolean open = !m.retracted() && (m.expiresAt() == null || now.isBefore(m.expiresAt()));
        String closed = m.retracted() ? "The image list was withdrawn." : "The image list expired at " + m.expiresAt() + ".";
        // Proven requests for this manifest, plus refused token requests that claimed to be this recipient for it.
        List<PullLog.Event> mine = allPulls.stream().filter(e -> m.manifestId().equals(e.manifestId())
                && (e.verified() || s.clientId().equals(e.clientId()))).toList();

        List<PullLog.Event> tokens = mine.stream().filter(e -> PullLog.TOKEN.equals(e.kind())).toList();
        boolean issued = tokens.stream().anyMatch(e -> e.status() == 200);
        List<Test> out = new ArrayList<>();
        if (issued) {
            long refused = tokens.stream().filter(e -> e.status() != 200).count();
            out.add(test(TOKEN, PASS, refused == 0 ? "" : refused + " earlier request(s) were refused first.", lines(tokens)));
        } else if (!tokens.isEmpty()) {
            PullLog.Event last = tokens.get(tokens.size() - 1);
            out.add(test(TOKEN, FAIL, "Refused: HTTP " + last.status() + " " + nz(last.detail())
                    + ". The request is matched to you by the client name it claimed, which this server could not confirm.", lines(tokens)));
        } else {
            out.add(test(TOKEN, open ? WAIT : FAIL, open ? "No token request for this referral's image list yet." : closed + " No token was asked for in time."));
        }

        List<PullLog.Event> reads = mine.stream().filter(e -> PullLog.MANIFEST.equals(e.kind())).toList();
        List<PullLog.Event> objects = mine.stream().filter(e -> PullLog.OBJECT.equals(e.kind())).toList();
        boolean read = reads.stream().anyMatch(e -> e.status() == 200);
        out.add(test(MANIFEST, read ? PASS : SKIP, read ? "" : "Not read from this server. That is allowed.", lines(reads)));

        Set<String> got = new LinkedHashSet<>();
        objects.stream().filter(e -> e.status() == 200 && e.entryId() != null).forEach(e -> got.add(e.entryId()));
        List<String> wanted = m.entries().stream().map(PerSendCopier.Entry::originalEntryId).toList();
        long have = wanted.stream().filter(got::contains).count();
        String count = have + " of " + wanted.size() + " attachments collected";
        out.add(test(OBJECTS, have == wanted.size() && !wanted.isEmpty() ? PASS : open ? WAIT : FAIL,
                have == wanted.size() ? count : open ? count + " so far." : count + ". " + closed, lines(objects)));
        return out;
    }

    private static List<String> lines(List<PullLog.Event> events) {
        return events.stream().map(e -> e.at() + " " + switch (e.kind()) {
            case PullLog.TOKEN -> "POST /arex/auth/token";
            case PullLog.MANIFEST -> "GET /arex/List/" + nz(e.manifestId());
            default -> "GET /arex/Binary (" + (e.entryId() == null ? "unknown image" : e.entryId()) + ")";
        } + " → HTTP " + e.status() + (e.detail() == null ? "" : " " + e.detail()) + (e.verified() ? "" : " (claimed by " + nz(e.clientId()) + ")")).toList();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}

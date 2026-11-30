package org.ohia.facade.web;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.ohia.facade.common.UseCase;
import org.ohia.facade.seed.PackageStore;
import org.ohia.facade.seed.SeedService;
import org.ohia.facade.send.PerSendCopier;
import org.ohia.facade.suite.OutgoingSuite;
import org.ohia.facade.suite.SuiteCsv;
import org.ohia.facade.suite.SuiteRun;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.ohia.facade.send.DeliveryLog;
import org.ohia.facade.send.SendRecord;
import org.ohia.facade.send.SendService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Organizer endpoints for sending. Protected by the shared S1 token like the rest of /ode/**. */
@RestController
public class SendController {

    private final SendService sendService;
    private final DeliveryLog log;
    private final PackageStore packages;
    private final SeedService seed;
    private final Clock clock;
    private final org.ohia.facade.hie.HieService hie;

    public SendController(SendService sendService, DeliveryLog log, PackageStore packages, SeedService seed, Clock clock, org.ohia.facade.hie.HieService hie) {
        this.hie = hie;
        this.packages = packages;
        this.seed = seed;
        this.clock = clock;
        this.sendService = sendService;
        this.log = log;
    }

    /**
     * Sends the UC07 referral to a registered tester. Answers 200 with the delivery outcome even
     * when the tester's server refuses it (outcome rejected-by-target) or cannot be reached
     * (unreachable), because that is a result of the test, not an error of this request.
     */
    @PostMapping("/ode/send")
    public SendRecord send(@RequestBody SendService.SendRequest request) {
        return sendService.send(request);
    }

    /**
     * Troubleshooting: builds the referral exactly as it would be sent and checks it, but sends nothing. Loads the
     * prepared data first if this server does not hold it yet. Answers with the checks and the Bundle.
     */
    @PostMapping("/ode/send/preview")
    public Map<String, Object> preview(@RequestParam(required = false) String useCase) {
        UseCase uc = UseCase.parseOrDefault(useCase);
        Map<String, Object> out = new LinkedHashMap<>();
        if (uc == UseCase.UC03) {
            com.fasterxml.jackson.databind.JsonNode bundle = uc03Bundle();
            out.put("useCase", uc.id());
            out.put("referralId", "REF-2026-UC03-001");
            out.put("sent", false);
            out.put("run", OutgoingSuite.run(uc.id(), "REF-2026-UC03-001", bundle, sendService.publicBaseUrl(), clock.instant()));
            out.put("bundle", bundle);
            return out;
        }
        PerSendCopier.Copy copy = copyFor(uc);
        out.put("useCase", uc.id());
        out.put("referralId", copy.referralId());
        out.put("sent", false);
        out.put("run", OutgoingSuite.run(uc.id(), copy.referralId(), copy.bundle(), sendService.publicBaseUrl(), clock.instant()));
        out.put("bundle", copy.bundle());
        return out;
    }

    /** The same checks as a CSV file, for sharing. */
    @PostMapping("/ode/send/preview/results.csv")
    public ResponseEntity<byte[]> previewCsv(@RequestParam(required = false) String useCase) {
        UseCase uc = UseCase.parseOrDefault(useCase);
        SuiteRun run;
        if (uc == UseCase.UC03) {
            run = OutgoingSuite.run(uc.id(), "REF-2026-UC03-001", uc03Bundle(), sendService.publicBaseUrl(), clock.instant());
        } else {
            PerSendCopier.Copy copy = copyFor(uc);
            run = OutgoingSuite.run(uc.id(), copy.referralId(), copy.bundle(), sendService.publicBaseUrl(), clock.instant());
        }
        return ResponseEntity.ok().contentType(new MediaType("text", "csv", StandardCharsets.UTF_8)).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"ohia-outgoing-referral-checks.csv\"").header("X-Content-Type-Options", "nosniff")
                .body(SuiteCsv.of(List.of(run)).getBytes(StandardCharsets.UTF_8));
    }

    private com.fasterxml.jackson.databind.JsonNode uc03Bundle() {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(hie.sampleBundle());
        } catch (java.io.IOException e) {
            throw new org.ohia.facade.common.BadDataException("The UC03 sample is not valid JSON.");
        }
    }

    private PerSendCopier.Copy copyFor(UseCase uc) {
        if (packages.load(uc).isEmpty()) {
            seed.seed(uc);
        }
        return sendService.preview(uc);
    }

    @GetMapping("/ode/sends")
    public List<SendRecord> recent(@RequestParam(defaultValue = "20") int limit) {
        return log.recent(Math.max(1, Math.min(limit, 100)));
    }

    @GetMapping("/ode/sends/{sendId}")
    public ResponseEntity<SendRecord> one(@PathVariable String sendId) {
        return log.find(sendId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }
}

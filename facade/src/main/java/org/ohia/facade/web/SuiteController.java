package org.ohia.facade.web;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.ohia.facade.receive.Receipt;
import org.ohia.facade.receive.ReceiptStore;
import org.ohia.facade.send.DeliveryLog;
import org.ohia.facade.send.SendRecord;
import org.ohia.facade.suite.PullLog;
import org.ohia.facade.suite.ReceivingSuite;
import org.ohia.facade.suite.SendingSuite;
import org.ohia.facade.suite.SuiteCsv;
import org.ohia.facade.suite.SuiteRun;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The developer's test suites: each received or sent referral judged test by test, and the same results as CSV.
 * Protected by the shared token like the rest of /ode/**. Running a suite changes nothing; it reads what was recorded.
 */
@RestController
public class SuiteController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ReceivingSuite receiving;
    private final SendingSuite sending;
    private final ReceiptStore receipts;
    private final DeliveryLog sends;
    private final PullLog pulls;

    public SuiteController(ReceivingSuite receiving, SendingSuite sending, ReceiptStore receipts, DeliveryLog sends, PullLog pulls) {
        this.receiving = receiving;
        this.sending = sending;
        this.receipts = receipts;
        this.sends = sends;
        this.pulls = pulls;
    }

    /** Both suites as lists of tests, before any run. */
    @GetMapping("/ode/tests/catalog")
    public ResponseEntity<List<Map<String, Object>>> catalog() {
        return json(List.of(
                suite(ReceivingSuite.ID, "You send to us", "Receiving tests: your system sends a referral to this server, and this server collects its images from you.",
                        ReceivingSuite.catalog()),
                suite(SendingSuite.ID, "We send to you", "Sending tests: this server sends a prepared referral to your system, and your system collects its images from this server.",
                        SendingSuite.catalog())));
    }

    /** The recent exchanges of one suite, newest first, each already judged, for the page's session list. */
    @GetMapping("/ode/tests/{suite:receiving|sending}")
    public ResponseEntity<List<SuiteRun>> recent(@PathVariable String suite, @RequestParam(defaultValue = "25") int limit) {
        return json(runs(suite, Math.max(1, Math.min(limit, 100))));
    }

    @GetMapping("/ode/tests/{suite:receiving|sending}/{id}")
    public ResponseEntity<SuiteRun> one(@PathVariable String suite, @PathVariable String id) {
        Optional<SuiteRun> run = ReceivingSuite.ID.equals(suite)
                ? (ReceiptStore.validReceiptId(id) ? receiving.run(id) : Optional.empty()) : sending.run(id);
        return run.map(SuiteController::json).orElseGet(() -> ResponseEntity.notFound().build());
    }

    /** One exchange's results as a CSV file. */
    @GetMapping("/ode/tests/{suite:receiving|sending}/{id}/results.csv")
    public ResponseEntity<byte[]> oneCsv(@PathVariable String suite, @PathVariable String id) {
        ResponseEntity<SuiteRun> run = one(suite, id);
        if (run.getBody() == null) {
            return ResponseEntity.notFound().build();
        }
        return csv(List.of(run.getBody()), "ohia-" + suite + "-tests.csv");
    }

    /** Every recent exchange of one suite, or of both, as one CSV file. */
    @GetMapping("/ode/tests/results.csv")
    public ResponseEntity<byte[]> allCsv(@RequestParam(defaultValue = "all") String suite, @RequestParam(defaultValue = "100") int limit) {
        int n = Math.max(1, Math.min(limit, 100));
        List<SuiteRun> runs = new ArrayList<>();
        if (!SendingSuite.ID.equals(suite)) {
            runs.addAll(runs(ReceivingSuite.ID, n));
        }
        if (!ReceivingSuite.ID.equals(suite)) {
            runs.addAll(runs(SendingSuite.ID, n));
        }
        return csv(runs, "ohia-test-results.csv");
    }

    private List<SuiteRun> runs(String suite, int limit) {
        if (ReceivingSuite.ID.equals(suite)) {
            return receipts.recent(limit).stream().map((Receipt r) -> receiving.run(r)).toList();
        }
        List<PullLog.Event> events = pulls.all();
        return sends.recent(limit).stream().map((SendRecord s) -> sending.run(s, events)).toList();
    }

    private static Map<String, Object> suite(String id, String title, String description, List<SuiteRun.Group> groups) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("id", id);
        s.put("title", title);
        s.put("description", description);
        s.put("scope", "Structural checks only. Resources are not validated against FHIR profiles.");
        s.put("groups", groups);
        return s;
    }

    private static <T> ResponseEntity<T> json(T body) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }

    private static ResponseEntity<byte[]> csv(List<SuiteRun> runs, String name) {
        return ResponseEntity.ok().contentType(CSV).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"").header("X-Content-Type-Options", "nosniff")
                .body(SuiteCsv.of(runs).getBytes(StandardCharsets.UTF_8));
    }
}

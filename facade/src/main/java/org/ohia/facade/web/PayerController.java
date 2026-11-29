package org.ohia.facade.web;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.ohia.facade.receive.PayerNotifications;
import org.ohia.facade.receive.Receipt;
import org.ohia.facade.receive.ReceiptStore;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The payer's view of what was received: the provider-to-payer referral notifications (UC07 interaction 1), newest
 * first, and findable later by referral id so a prior-authorization request or a claim can be tied to its referral.
 * Read-only. Under /ode, so it needs the shared token (Caddy, and OdeTokenFilter again).
 */
@RestController
public class PayerController {

    private static final TypeReference<List<PayerNotifications.Notification>> LIST = new TypeReference<>() {
    };
    private final ReceiptStore store;
    private final ObjectMapper mapper;

    public PayerController(ReceiptStore store, ObjectMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    /** One row of the feed: where it came from (the receipt) and the notification itself. */
    public record Row(String receiptId, Instant receivedAt, String useCase, String referralId, PayerNotifications.Notification notification) {
    }

    /**
     * @param referralId only notifications that arrived with this referral identifier (exact match); all if absent
     */
    @GetMapping("/ode/payer/notifications")
    public ResponseEntity<List<Row>> notifications(@RequestParam(required = false) String referralId,
            @RequestParam(defaultValue = "50") int limit) {
        int n = Math.max(1, Math.min(limit, 100));
        String only = referralId == null || referralId.isBlank() ? null : referralId;
        List<Row> rows = new ArrayList<>();
        for (Receipt r : store.recent(1000)) {
            if (rows.size() >= n) {
                break;
            }
            if (only != null && !only.equals(r.referralId())) {
                continue;
            }
            byte[] bytes = store.notifications(r.id()).orElse(null);
            if (bytes == null) {
                continue;
            }
            try {
                for (PayerNotifications.Notification x : mapper.readValue(bytes, LIST)) {
                    if (rows.size() < n) {
                        rows.add(new Row(r.id(), r.receivedAt(), r.useCase(), r.referralId(), x));
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").body(rows);
    }
}

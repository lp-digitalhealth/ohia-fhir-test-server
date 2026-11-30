package org.ohia.facade.receive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import org.ohia.facade.arexclient.ArexClient;
import org.ohia.facade.common.UpstreamException;
import org.ohia.facade.common.UseCase;
import org.ohia.facade.seed.PackageIndex;
import org.ohia.facade.seed.PackageReader;
import org.ohia.facade.seed.PackageStore;
import org.ohia.facade.seed.SeedService;
import org.springframework.stereotype.Service;

/**
 * Puts this server's own copy of a use case's sample referral on the RECEIVING side, so the receiving-practice and plan
 * views have a complete record to show when no partner has sent one. It is an organizer's convenience, not an exchange:
 * the referral is stored exactly as a partner's would be, but its images are copied from this server's seeded files
 * instead of being pulled from a sender with ARex. The receipt says so (finding {@code SAMPLE_LOADED_LOCALLY}), and no
 * step claims a callback happened.
 */
@Service
public class SampleLoader {

    public static final String FINDING = "SAMPLE_LOADED_LOCALLY";

    private final SeedService seed;
    private final PackageStore packages;
    private final PackageReader reader;
    private final ReceiveService receive;
    private final ReceiptStore receipts;

    public SampleLoader(SeedService seed, PackageStore packages, PackageReader reader, ReceiveService receive, ReceiptStore receipts) {
        this.seed = seed;
        this.packages = packages;
        this.reader = reader;
        this.receive = receive;
        this.receipts = receipts;
    }

    public Receipt load(UseCase useCase) {
        if (packages.load(useCase).isEmpty()) {
            seed.seed(useCase); // fetches the pinned data and verifies each image's digest; throws if anything is wrong
        }
        PackageIndex index = packages.load(useCase).orElseThrow();
        ObjectNode bundle = reader.readBundle(useCase);
        Receipt pending = receive.accept(useCase, bundle.toString()).pending();

        List<Receipt.ReceiptObject> objects = new ArrayList<>();
        for (JsonNode e : bundle.get("entry")) {
            JsonNode r = e.path("resource");
            PackageIndex.Payload declared = index.payloads().stream().filter(p -> p.entryId().equals(r.path("id").asText())).findFirst().orElse(null);
            if (!"DocumentReference".equals(r.path("resourceType").asText()) || declared == null) {
                continue;
            }
            byte[] bytes = packages.payload(declared.entryId())
                    .orElseThrow(() -> new UpstreamException(500, "The seeded file for " + declared.entryId() + " is missing. Re-seed with POST /ode/admin/seed?useCase=" + useCase.id() + "."));
            String sha = SeedService.sha256(bytes);
            boolean matches = sha.equalsIgnoreCase(declared.sha256());
            String type = ImageSniffer.sniff(bytes);
            String key = ReceiptStore.safeEntryName(declared.entryId());
            if (matches) {
                receipts.saveImage(pending.id(), key, bytes);
            }
            objects.add(new Receipt.ReceiptObject(declared.entryId(), key, r.path("content").path(0).path("attachment").path("url").asText(null), declared.contentType(),
                    declared.size(), declared.sha256(), matches ? "saved" : "digest-mismatch", bytes.length, sha, matches ? type : null, matches && type != null, pending.manifestId()));
        }
        List<ArexClient.Finding> findings = new ArrayList<>(pending.findings());
        findings.add(new ArexClient.Finding(FINDING, "local",
                "This is this server's own sample, loaded by an organizer. The referral is stored as a partner's would be, but the " + objects.size()
                        + " image(s) were copied from this server's seeded files (data version " + index.ref() + "). No sender was called and no ARex pull was made."));
        Receipt done = new Receipt(pending.id(), pending.receivedAt(), pending.referralId(), pending.manifestId(), true, pending.hapiEntries(), null, null, null, null,
                List.of(new ArexClient.Step("sample", true, "loaded from this server's own copy; no callback to a sender")), objects, findings, useCase.id(), Receipt.COMPLETE);
        receipts.saveReceipt(done);
        return done;
    }
}

package org.ohia.facade.receive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.ohia.facade.arexclient.ArexClient;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.common.UpstreamException;
import org.ohia.facade.common.UseCase;
import org.ohia.facade.seed.PackageIndex;
import org.ohia.facade.seed.PackageReader;
import org.ohia.facade.config.OutcomeProperties;
import org.ohia.facade.seed.PackageStore;
import org.ohia.facade.seed.RemoteFetcher;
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

    private final OutcomeProperties outcome;
    private final RemoteFetcher fetcher;
    private final ObjectMapper mapper;

    public SampleLoader(SeedService seed, PackageStore packages, PackageReader reader, ReceiveService receive, ReceiptStore receipts,
            OutcomeProperties outcome, RemoteFetcher fetcher, ObjectMapper mapper) {
        this.outcome = outcome;
        this.fetcher = fetcher;
        this.mapper = mapper;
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
            String type = Attachments.sniff(bytes, declared.contentType());
            String key = ReceiptStore.safeEntryName(declared.entryId());
            if (matches) {
                receipts.saveImage(pending.id(), key, bytes);
            }
            objects.add(new Receipt.ReceiptObject(declared.entryId(), key, r.path("content").path(0).path("attachment").path("url").asText(null), declared.contentType(),
                    declared.size(), declared.sha256(), matches ? "saved" : "digest-mismatch", bytes.length, sha, matches ? type : null, matches && type != null && type.startsWith("image/"), pending.manifestId()));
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

    /**
     * This server's own "referral closed" sample (interaction 4 of UC07 or UC04a): the treating practice's report back, filed on the
     * receiving side as a partner's would be. The Bundle and every file its image lists point at are fetched from the
     * pinned data commit, and a file is kept only if its bytes match the digest the Bundle declares for it.
     */
    public Receipt loadOutcome(UseCase useCase) {
        OutcomeProperties.Sample sample = switch (useCase) {
            case UC07 -> outcome.uc07();
            case UC04A -> outcome.uc04a();
            default -> throw new BadDataException("Only UC07 and UC04a have a closed-referral sample (interaction 4).");
        };
        if (sample.bundle() == null || sample.bundle().isBlank()) {
            throw new BadDataException("The outcome sample is not configured (facade.outcome).");
        }
        JsonNode bundle;
        try {
            bundle = mapper.readTree(fetch(sample.bundle()));
        } catch (IOException e) {
            throw new BadDataException("The outcome sample Bundle is not valid JSON.");
        }
        if (!"Bundle".equals(bundle.path("resourceType").asText()) || !bundle.path("entry").isArray()) {
            throw new BadDataException("The outcome sample file is not a Bundle.");
        }
        Map<String, byte[]> files = new LinkedHashMap<>();
        sample.payloads().forEach((entryId, path) -> files.put(entryId, fetch(path)));
        Receipt pending = receive.accept(useCase, bundle.toString()).pending();

        // which manifest lists which entry, so each object can say where it belongs
        Map<String, String> manifestOf = new LinkedHashMap<>();
        for (JsonNode e : bundle.get("entry")) {
            JsonNode r = e.path("resource");
            if ("List".equals(r.path("resourceType").asText())) {
                for (JsonNode item : r.path("entry")) {
                    manifestOf.put(item.path("item").path("reference").asText(""), r.path("id").asText());
                }
            }
        }
        List<Receipt.ReceiptObject> objects = new ArrayList<>();
        for (JsonNode e : bundle.get("entry")) {
            JsonNode r = e.path("resource");
            String id = r.path("id").asText();
            if (!"DocumentReference".equals(r.path("resourceType").asText()) || !manifestOf.containsKey("DocumentReference/" + id)) {
                continue;
            }
            JsonNode a = r.path("content").path(0).path("attachment");
            String declared = "";
            for (JsonNode ext : a.path("extension")) {
                for (JsonNode part : ext.path("extension")) {
                    if (ext.path("url").asText().endsWith("/arex-digest") && "value".equals(part.path("url").asText())) {
                        declared = part.path("valueString").asText("");
                    }
                }
            }
            String key = ReceiptStore.safeEntryName(id);
            byte[] bytes = files.get(id);
            if (bytes == null) {
                objects.add(new Receipt.ReceiptObject(id, key, a.path("url").asText(null), a.path("contentType").asText(null), a.path("size").asLong(), declared,
                        "not-in-sample", 0, null, null, false, manifestOf.get("DocumentReference/" + id)));
                continue;
            }
            String sha = SeedService.sha256(bytes);
            boolean matches = sha.equalsIgnoreCase(declared);
            String type = Attachments.sniff(bytes, a.path("contentType").asText(null));
            if (matches) {
                receipts.saveImage(pending.id(), key, bytes);
            }
            objects.add(new Receipt.ReceiptObject(id, key, a.path("url").asText(null), a.path("contentType").asText(null), a.path("size").asLong(), declared,
                    matches ? "saved" : "digest-mismatch", bytes.length, sha, matches ? type : null, matches && type != null && type.startsWith("image/"), manifestOf.get("DocumentReference/" + id)));
        }
        List<ArexClient.Finding> findings = new ArrayList<>(pending.findings());
        findings.add(new ArexClient.Finding(FINDING, "local",
                "This is this server's own sample of a closed referral (" + useCase.id().toUpperCase(java.util.Locale.ROOT) + " interaction 4), loaded by an organizer. It is stored as a partner's would be, but the "
                        + objects.size() + " file(s) were copied from the data repository (data version " + outcome.dataRef() + "). No sender was called and no ARex pull was made."));
        Receipt done = new Receipt(pending.id(), pending.receivedAt(), pending.referralId(), pending.manifestId(), true, pending.hapiEntries(), null, null, null, null,
                List.of(new ArexClient.Step("sample", true, "loaded from the pinned data; no callback to a sender")), objects, findings, useCase.id(), Receipt.COMPLETE);
        receipts.saveReceipt(done);
        return done;
    }

    private byte[] fetch(String path) {
        String base = outcome.dataBaseUrl().replaceAll("/+$", "");
        return fetcher.fetch(base + "/" + outcome.dataRef() + "/" + path.replaceAll("^/+", ""), 3_000_000);
    }
}

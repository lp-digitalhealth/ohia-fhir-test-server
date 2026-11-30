package org.ohia.facade.hie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.ohia.facade.clients.ClientEntry;
import org.ohia.facade.clients.ClientRegistry;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.common.UseCase;
import org.ohia.facade.config.HieProperties;
import org.ohia.facade.config.StoryProperties;
import org.ohia.facade.receive.ReceiveService;
import org.ohia.facade.receive.Receipt;
import org.ohia.facade.seed.RemoteFetcher;
import org.ohia.facade.send.DeliveryLog;
import org.ohia.facade.send.OutboundClient;
import org.ohia.facade.send.SendRecord;
import org.ohia.facade.send.SsrfGuard;
import org.springframework.stereotype.Service;

/**
 * The HIE seat (UC03's "Connie"): takes a Bundle from a sender, works out from the Bundle who sent it and who it is
 * for, writes that down, and passes the Bundle on UNCHANGED. It is a relay: it stores nothing clinical of its own.
 *
 * <p>Where it goes: an organization this server also plays is delivered inside this server (its receiving side); an
 * organization a registered tester plays is posted to that tester's first allowed address. Anything else has no route
 * and is refused, so the hub can never be used to post to an address nobody registered.
 */
@Service
public class HieService {

    /** What the sender is told, and the custody record written for it. */
    public record Routed(HieStore.Route route, String transactionResponse) {
    }

    private final HieProperties props;
    private final StoryProperties story;
    private final HieStore store;
    private final ReceiveService receive;
    private final ClientRegistry registry;
    private final SsrfGuard guard;
    private final OutboundClient outbound;
    private final RemoteFetcher fetcher;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final DeliveryLog sends;
    private String sample;

    /** The referral id in the published UC03 Bundle. */
    static final String SAMPLE_REFERRAL_ID = "REF-2026-UC03-001";

    public HieService(HieProperties props, StoryProperties story, HieStore store, ReceiveService receive, ClientRegistry registry, SsrfGuard guard,
            OutboundClient outbound, RemoteFetcher fetcher, ObjectMapper mapper, Clock clock, DeliveryLog sends) {
        this.sends = sends;
        this.props = props;
        this.story = story;
        this.store = store;
        this.receive = receive;
        this.registry = registry;
        this.guard = guard;
        this.outbound = outbound;
        this.fetcher = fetcher;
        this.mapper = mapper;
        this.clock = clock;
    }

    public Routed route(String body) {
        return route(body, null, null);
    }

    /**
     * @param forcedClientId organizer only: pass the Bundle to this registered tester whatever organization it is for
     *                       (a participant who brings the receiving system); null for normal routing
     * @param bearer         that tester's access token for this one delivery, never stored; may be null
     */
    public Routed route(String body, String forcedClientId, String bearer) {
        JsonNode bundle;
        try {
            bundle = mapper.readTree(body);
        } catch (IOException e) {
            throw new BadDataException("The body is not valid JSON.");
        }
        if (!"Bundle".equals(bundle.path("resourceType").asText()) || !bundle.path("entry").isArray() || bundle.path("entry").isEmpty()) {
            throw new BadDataException("The HIE accepts a FHIR Bundle with entries.");
        }
        Map<String, JsonNode> byRef = new HashMap<>();
        JsonNode referral = null;
        for (JsonNode e : bundle.get("entry")) {
            JsonNode r = e.path("resource");
            if (r.isObject()) {
                byRef.put(r.path("resourceType").asText() + "/" + r.path("id").asText(), r);
                if (referral == null && "ServiceRequest".equals(r.path("resourceType").asText())) {
                    referral = r;
                }
            }
        }
        if (referral == null) {
            throw new BadDataException("The HIE seat routes referrals for now: the Bundle holds no ServiceRequest to say who it is from and who it is for.");
        }
        String sender = organizationOf(referral.path("requester").path("reference").asText(""), byRef);
        String recipient = organizationOf(referral.path("performer").path(0).path("reference").asText(""), byRef);
        if (recipient == null) {
            throw new BadDataException("The referral's performer does not lead to an Organization in the Bundle, so the HIE cannot tell who it is for.");
        }
        String referralId = null;
        for (JsonNode id : referral.path("identifier")) {
            if ("urn:ohia:referral-id".equals(id.path("system").asText())) {
                referralId = id.path("value").asText(null);
            }
        }
        String id = UUID.randomUUID().toString();
        Instant received = clock.instant();
        int entries = bundle.get("entry").size();
        String senderName = sender == null ? null : byRef.get(sender).path("name").asText(null);
        String recipientName = byRef.get(recipient).path("name").asText(null);

        // A tester the organizer registered for UC03 as this organization takes the place of this server's own receiver.
        ClientEntry partner = forcedClientId != null
                ? registry.find(forcedClientId).orElseThrow(() -> new BadDataException("Unknown client '" + forcedClientId + "'."))
                : registry.all().stream().filter(c -> c.organizationsByUseCase() != null && recipient.equals(c.organizationsByUseCase().get(UseCase.UC03.id())))
                        .findFirst().orElse(null);
        if (partner == null && props.selfOrganizations().contains(recipient)) {
            ReceiveService.Accepted accepted = receive.accept(UseCase.UC03, body);
            Receipt receipt = receive.complete(accepted);
            HieStore.Route route = new HieStore.Route(id, received, clock.instant(), props.name(), "referral", referralId, sender, senderName, recipient,
                    recipientName, entries, "this server", "delivered", 200, null, receipt.id());
            store.append(route);
            return new Routed(route, accepted.transactionResponse());
        }
        if (partner == null) {
            partner = registry.all().stream().filter(c -> c.plays(recipient)).findFirst().orElse(null);
        }
        if (partner == null || partner.allowedTargetPrefixes().isEmpty()) {
            store.append(new HieStore.Route(id, received, null, props.name(), "referral", referralId, sender, senderName, recipient, recipientName, entries,
                    null, "no-route", 0, "No registered system plays " + recipient + ".", null));
            throw new BadDataException("The HIE has no route for " + recipient + ". The organizer must register a system that plays it.");
        }
        URI target = guard.validate(partner.allowedTargetPrefixes().get(0).replaceAll("/+$", ""));
        OutboundClient.Delivery d = outbound.post(target, body, bearer);
        String outcome = d.status() >= 200 && d.status() < 300 ? "delivered" : d.status() < 0 ? "unreachable" : "rejected-by-recipient";
        HieStore.Route route = new HieStore.Route(id, received, clock.instant(), props.name(), "referral", referralId, sender, senderName, recipient,
                recipientName, entries, partner.clientId(), outcome, d.status(), d.error() != null ? d.error() : d.excerpt(), null);
        store.append(route);
        return new Routed(route, "delivered".equals(outcome) && d.excerpt() != null && d.excerpt().contains("\"Bundle\"") ? d.excerpt() : null);
    }

    /** The UC03 referral this server sends when it plays the medical sender: the published Bundle at the pinned commit. */
    public synchronized String sampleBundle() {
        if (sample == null) {
            if (props.sampleBundle() == null || props.sampleBundle().isBlank()) {
                throw new BadDataException("The HIE sample is not configured (facade.hie.sample-bundle).");
            }
            String base = story.dataBaseUrl().replaceAll("/+$", "");
            byte[] bytes = fetcher.fetch(base + "/" + story.dataRef() + "/" + props.sampleBundle().replaceAll("^/+", ""), 3_000_000);
            sample = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        }
        return sample;
    }

    /** Organizer only: this server plays the sender and posts its UC03 referral to its own HIE seat. */
    public Routed routeSample() {
        return route(sampleBundle(), null, null);
    }

    /**
     * Organizer only: this server plays the sender and posts its UC03 referral to a PARTNER's HIE (a participant who
     * brings the exchange). Same guards as any send: a registered tester, its first allowed address, the SSRF check.
     */
    public SendRecord sendVia(String clientId, String bearer) {
        ClientEntry hub = registry.find(clientId).orElseThrow(() -> new BadDataException("Unknown client '" + clientId + "'."));
        if (hub.allowedTargetPrefixes().isEmpty()) {
            throw new BadDataException("Client '" + clientId + "' has no allowed address to send to.");
        }
        String target = hub.allowedTargetPrefixes().get(0).replaceAll("/+$", "");
        URI uri = guard.validate(target);
        Instant now = clock.instant();
        OutboundClient.Delivery d = outbound.post(uri, sampleBundle(), bearer);
        String outcome = d.status() >= 200 && d.status() < 300 ? "delivered" : d.status() < 0 ? "unreachable" : "rejected-by-target";
        SendRecord record = new SendRecord(UUID.randomUUID().toString(), now, hub.clientId(), target, SAMPLE_REFERRAL_ID, null, null, outcome,
                d.status(), d.excerpt(), d.millis(), d.error(), UseCase.UC03.id());
        sends.append(record);
        return record;
    }

    /** The Organization behind a requester or performer: itself, or the organization of a role or service. */
    private static String organizationOf(String reference, Map<String, JsonNode> byRef) {
        String[] parts = reference.split("/");
        String key = parts.length >= 2 ? parts[parts.length - 2] + "/" + parts[parts.length - 1] : reference;
        JsonNode r = byRef.get(key);
        if (r == null) {
            return null;
        }
        String org = switch (r.path("resourceType").asText()) {
            case "Organization" -> key;
            case "PractitionerRole" -> r.path("organization").path("reference").asText(null);
            case "HealthcareService" -> r.path("providedBy").path("reference").asText(null);
            default -> null;
        };
        return org != null && byRef.containsKey(org) ? org : null;
    }
}

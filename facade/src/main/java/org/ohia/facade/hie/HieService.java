package org.ohia.facade.hie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
    public record Routed(HieStore.Route route, String transactionResponse, List<HieStore.Route> all) {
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
    private final Map<Integer, String> samples = new HashMap<>();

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
        List<JsonNode> resources = new ArrayList<>();
        for (JsonNode e : bundle.get("entry")) {
            JsonNode r = e.path("resource");
            if (r.isObject()) {
                byRef.put(r.path("resourceType").asText() + "/" + r.path("id").asText(), r);
                resources.add(r);
            }
        }
        List<Delivery> deliveries = deliveries(resources, byRef);
        if (deliveries.isEmpty()) {
            throw new BadDataException("The HIE cannot tell what this Bundle delivers: it holds no referral (ServiceRequest with a referral id), "
                    + "no records delivery (a Task whose focus is a Bundle) and no summary delivery (a Task whose focus is a ClinicalImpression).");
        }
        Instant received = clock.instant();
        int entries = bundle.get("entry").size();

        // Decide every hop before anything is passed on: either all recipients can be reached, or nothing is delivered.
        List<ClientEntry> partners = new ArrayList<>();
        for (Delivery d : deliveries) {
            if (d.recipient() == null) {
                throw new BadDataException("The HIE cannot tell who the " + d.kind() + " (" + d.what() + ") is for: no recipient organization could be read from the Bundle.");
            }
            ClientEntry partner = forcedClientId != null
                    ? registry.find(forcedClientId).orElseThrow(() -> new BadDataException("Unknown client '" + forcedClientId + "'."))
                    // A tester the organizer registered for UC03 as this organization takes the place of this server's own seat.
                    : registry.all().stream().filter(c -> c.organizationsByUseCase() != null && d.recipient().equals(c.organizationsByUseCase().get(UseCase.UC03.id())))
                            .findFirst().orElse(null);
            if (partner == null && !props.selfOrganizations().contains(d.recipient())) {
                partner = registry.all().stream().filter(c -> c.plays(d.recipient())).findFirst().orElse(null);
                if (partner == null || partner.allowedTargetPrefixes().isEmpty()) {
                    store.append(new HieStore.Route(UUID.randomUUID().toString(), received, null, props.name(), d.kind(), d.referralId(), d.sender(),
                            name(d.sender(), byRef), d.recipient(), name(d.recipient(), byRef), entries, null, "no-route", 0,
                            "No registered system plays " + d.recipient() + ".", null, d.what()));
                    throw new BadDataException("The HIE has no route for " + d.recipient() + ". The organizer must register a system that plays it.");
                }
            }
            partners.add(partner);
        }

        List<HieStore.Route> routes = new ArrayList<>();
        String answer = null;
        for (int i = 0; i < deliveries.size(); i++) {
            Delivery d = deliveries.get(i);
            ClientEntry partner = partners.get(i);
            String id = UUID.randomUUID().toString();
            HieStore.Route route;
            if (partner == null) {
                ReceiveService.Accepted accepted = receive.accept(UseCase.UC03, body);
                Receipt receipt = receive.complete(accepted);
                answer = answer == null ? accepted.transactionResponse() : answer;
                route = new HieStore.Route(id, received, clock.instant(), props.name(), d.kind(), d.referralId(), d.sender(), name(d.sender(), byRef), d.recipient(),
                        name(d.recipient(), byRef), entries, "this server", "delivered", 200, null, receipt.id(), d.what());
            } else {
                URI target = guard.validate(partner.allowedTargetPrefixes().get(0).replaceAll("/+$", ""));
                OutboundClient.Delivery sent = outbound.post(target, body, bearer);
                String outcome = sent.status() >= 200 && sent.status() < 300 ? "delivered" : sent.status() < 0 ? "unreachable" : "rejected-by-recipient";
                if (answer == null && "delivered".equals(outcome) && sent.excerpt() != null && sent.excerpt().contains("\"Bundle\"")) {
                    answer = sent.excerpt();
                }
                route = new HieStore.Route(id, received, clock.instant(), props.name(), d.kind(), d.referralId(), d.sender(), name(d.sender(), byRef), d.recipient(),
                        name(d.recipient(), byRef), entries, partner.clientId(), outcome, sent.status(), sent.error() != null ? sent.error() : sent.excerpt(), null, d.what());
            }
            store.append(route);
            routes.add(route);
        }
        return new Routed(routes.get(0), answer, List.copyOf(routes));
    }

    /** One thing a Bundle delivers: what it is, who it is from and who it is for. */
    record Delivery(String kind, String what, String sender, String recipient, String referralId, Instant when) {
    }

    /**
     * What this Bundle is here to deliver. The published Bundles are cumulative (a later one repeats everything before
     * it), so a Bundle can hold a referral, an earlier records delivery and two summary deliveries at once. The HIE
     * carries the NEWEST kind: the referral, the records, or the summaries, by the time each was written.
     */
    static List<Delivery> deliveries(List<JsonNode> resources, Map<String, JsonNode> byRef) {
        String referralId = null;
        List<Delivery> all = new ArrayList<>();
        for (JsonNode r : resources) {
            if ("ServiceRequest".equals(r.path("resourceType").asText())) {
                for (JsonNode id : r.path("identifier")) {
                    if (REFERRAL_ID_SYSTEM.equals(id.path("system").asText())) {
                        referralId = id.path("value").asText(null);
                        all.add(new Delivery("referral", "ServiceRequest/" + r.path("id").asText(), organizationOf(r.path("requester").path("reference").asText(""), byRef),
                                organizationOf(r.path("performer").path(0).path("reference").asText(""), byRef), referralId, when(r.path("authoredOn").asText(""))));
                    }
                }
            }
        }
        if (all.isEmpty()) {
            // a referral with no referral id is still a referral, when it is the only ServiceRequest
            List<JsonNode> requests = resources.stream().filter(r -> "ServiceRequest".equals(r.path("resourceType").asText())).toList();
            if (requests.size() == 1) {
                JsonNode r = requests.get(0);
                all.add(new Delivery("referral", "ServiceRequest/" + r.path("id").asText(), organizationOf(r.path("requester").path("reference").asText(""), byRef),
                        organizationOf(r.path("performer").path(0).path("reference").asText(""), byRef), null, when(r.path("authoredOn").asText(""))));
            }
        }
        for (JsonNode t : resources) {
            if (!"Task".equals(t.path("resourceType").asText())) {
                continue;
            }
            String focus = tail(t.path("focus").path("reference").asText(""));
            String sender = organizationOf(t.path("requester").path("reference").asText(""), byRef);
            if (focus.startsWith("Bundle/")) {
                all.add(new Delivery("records", focus, sender, organizationOf(t.path("owner").path("reference").asText(""), byRef), referralId, when(t.path("authoredOn").asText(""))));
            } else if (focus.startsWith("ClinicalImpression/")) {
                all.add(new Delivery("summary", focus, sender, summaryRecipient(t, focus, resources, byRef), referralId, when(t.path("authoredOn").asText(""))));
            }
        }
        Instant newest = all.stream().map(Delivery::when).max(Instant::compareTo).orElse(Instant.EPOCH);
        String kind = all.stream().filter(d -> d.when().equals(newest)).map(Delivery::kind).findFirst().orElse(null);
        return all.stream().filter(d -> d.kind().equals(kind) && d.when().equals(newest)).toList();
    }

    /**
     * Who a summary is for: Task.restriction.recipient when the sender gives it; otherwise the destination named in an
     * AuditEvent about the same summary (the published UC03 data names the recipient only there).
     */
    private static String summaryRecipient(JsonNode task, String focus, List<JsonNode> resources, Map<String, JsonNode> byRef) {
        String stated = organizationOf(task.path("restriction").path("recipient").path(0).path("reference").asText(""), byRef);
        if (stated != null) {
            return stated;
        }
        for (JsonNode a : resources) {
            if (!"AuditEvent".equals(a.path("resourceType").asText())) {
                continue;
            }
            boolean about = false;
            for (JsonNode e : a.path("entity")) {
                about = about || focus.equals(tail(e.path("what").path("reference").asText("")));
            }
            if (about) {
                for (JsonNode agent : a.path("agent")) {
                    if ("110152".equals(agent.path("type").path("coding").path(0).path("code").asText())) {
                        return organizationOf(agent.path("who").path("reference").asText(""), byRef);
                    }
                }
            }
        }
        return null;
    }

    private static Instant when(String text) {
        try {
            return java.time.OffsetDateTime.parse(text).toInstant();
        } catch (java.time.format.DateTimeParseException e) {
            try {
                return java.time.LocalDate.parse(text).atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
            } catch (java.time.format.DateTimeParseException e2) {
                return Instant.EPOCH;
            }
        }
    }

    private static String tail(String reference) {
        String[] parts = reference.split("/");
        return parts.length >= 2 ? parts[parts.length - 2] + "/" + parts[parts.length - 1] : reference;
    }

    private static String name(String organization, Map<String, JsonNode> byRef) {
        return organization == null || !byRef.containsKey(organization) ? null : byRef.get(organization).path("name").asText(null);
    }

    private static final String REFERRAL_ID_SYSTEM = "urn:ohia:referral-id";

    /** The UC03 referral this server sends when it plays the medical sender: the published Bundle at the pinned commit. */
    public String sampleBundle() {
        return sampleBundle(1);
    }

    /**
     * A message of the UC03 story, as published at the pinned commit: 1 the referral, 2 the medical records sent ahead
     * of the visit, 4 the dentist's two summaries. The Bundles are the story's own (facade.story.uc03-steps).
     */
    public synchronized String sampleBundle(int step) {
        if (step != 1 && step != 2 && step != 4) {
            throw new BadDataException("UC03 messages that travel through the HIE are step 1 (referral), 2 (records ahead) and 4 (summaries).");
        }
        return samples.computeIfAbsent(step, n -> {
            String path = n == 1 && props.sampleBundle() != null && !props.sampleBundle().isBlank() ? props.sampleBundle()
                    : story.uc03Steps().size() >= n ? story.uc03Steps().get(n - 1) : null;
            if (path == null) {
                throw new BadDataException("The UC03 sample for step " + n + " is not configured (facade.story.uc03-steps).");
            }
            String base = story.dataBaseUrl().replaceAll("/+$", "");
            byte[] bytes = fetcher.fetch(base + "/" + story.dataRef() + "/" + path.replaceAll("^/+", ""), 3_000_000);
            return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        });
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
        return sendVia(clientId, bearer, 1);
    }

    public SendRecord sendVia(String clientId, String bearer, int step) {
        ClientEntry hub = registry.find(clientId).orElseThrow(() -> new BadDataException("Unknown client '" + clientId + "'."));
        if (hub.allowedTargetPrefixes().isEmpty()) {
            throw new BadDataException("Client '" + clientId + "' has no allowed address to send to.");
        }
        String target = hub.allowedTargetPrefixes().get(0).replaceAll("/+$", "");
        URI uri = guard.validate(target);
        Instant now = clock.instant();
        OutboundClient.Delivery d = outbound.post(uri, sampleBundle(step), bearer);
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

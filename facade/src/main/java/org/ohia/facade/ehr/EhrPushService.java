package org.ohia.facade.ehr;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.ohia.facade.clients.ClientEntry;
import org.ohia.facade.clients.ClientRegistry;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.common.ForbiddenTargetException;
import org.ohia.facade.config.EhrProperties;
import org.ohia.facade.send.OutboundClient;
import org.ohia.facade.send.SendService;
import org.ohia.facade.send.SsrfGuard;
import org.springframework.stereotype.Service;

/**
 * Builds a referral from the practice's records and pushes it to a 360X bridge over HTTPS. That step is not 360X, which
 * uses Direct secure email; the package is.
 *
 * <p>The same rules as SendService: a registered client, an address on its list, and a safe address, all checked before
 * anything is built or written. The message is recorded before it goes out, and the answer after. A token is never recorded.
 */
@Service
public class EhrPushService {

    /** All empty: the bridge in this server's settings. */
    public record PushRequest(String clientId, String targetUrl, String bearerToken) {
    }

    private static final int MAX_ANSWER = 50_000_000;   // the bridge returns the whole FHIR Bundle, twice
    private static final int KEPT_WORDS = 2000;

    private final EhrDatabase database;
    private final EhrRecords records;
    private final EhrProperties props;
    private final ClientRegistry registry;
    private final SsrfGuard guard;
    private final OutboundClient outbound;
    private final ObjectMapper mapper;
    private final Clock clock;

    public EhrPushService(EhrDatabase database, EhrRecords records, EhrProperties props, ClientRegistry registry, SsrfGuard guard,
            OutboundClient outbound, ObjectMapper mapper, Clock clock) {
        this.database = database;
        this.records = records;
        this.props = props;
        this.registry = registry;
        this.guard = guard;
        this.outbound = outbound;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** The bridge in the settings, and whether a push to it can work. Never its token. */
    public Map<String, Object> bridge() {
        EhrProperties.Bridge b = props.bridge();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("clientId", b.clientId());
        m.put("url", b.url());
        m.put("registered", registry.find(b.clientId()).filter(c -> SendService.allowedByPrefix(c, b.url())).isPresent());
        m.put("tokenSet", !blank(b.token()));
        return m;
    }

    /** The message as it would be sent now. Nothing is sent or recorded. */
    public Map<String, Object> preview(String referralId) {
        ReferralRequest360x.Built built = build(referralId, clock.instant());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("referralId", referralId);
        m.put("controlId", built.controlId());
        m.put("hl7v2", built.hl7v2());
        m.put("document", built.document());
        m.put("packageBytes", built.packageZip().length);
        return m;
    }

    public JsonNode push(String referralId, PushRequest request) {
        PushRequest r = request == null ? new PushRequest(null, null, null) : request;
        EhrProperties.Bridge own = props.bridge();
        if (blank(r.clientId()) != blank(r.targetUrl())) {
            throw new BadDataException("Give both clientId and targetUrl, or neither to use this server's own bridge.");
        }
        String clientId = blank(r.clientId()) ? own.clientId() : r.clientId().trim();
        String target = blank(r.targetUrl()) ? own.url() : r.targetUrl().trim();
        ClientEntry client = registry.find(clientId)
                .orElseThrow(() -> new BadDataException("Unknown client '" + clientId + "'. The organizer must register the bridge first."));
        if (!SendService.allowedByPrefix(client, target)) {
            throw new ForbiddenTargetException("The target URL is not in this client's allowed target prefixes.");
        }
        URI uri = guard.validate(target);
        boolean ownBridge = clientId.equals(own.clientId()) && target.equals(own.url());
        String token = !blank(r.bearerToken()) ? r.bearerToken().trim() : ownBridge ? own.token() : null;
        OutboundClient.checkToken(token);   // before anything is recorded

        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        ReferralRequest360x.Built built = build(referralId, now);
        database.inTransaction(db -> db.update("INSERT INTO ehr.outbound_message (id, referral_order_id, control_id, created_at, client_id, target_url, "
                + "hl7v2, document, package, outcome) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'sending')",
                id, referralId, built.controlId(), Timestamp.from(now), clientId, target, built.hl7v2(), built.document(), built.packageZip()));

        OutboundClient.Delivery d = outbound.post(uri, built.packageZip(), "application/zip", "application/json", token, MAX_ANSWER, MAX_ANSWER);
        String outcome = d.status() < 0 ? "unreachable" : d.status() >= 200 && d.status() < 300 ? "delivered" : "rejected-by-target";
        database.inTransaction(db -> db.update("UPDATE ehr.outbound_message SET outcome = ?, http_status = ?, answer = ?, error = ?, millis = ? WHERE id = ?",
                outcome, d.status() < 0 ? null : d.status(), answer(without(token, d.excerpt())), without(token, d.error()), d.millis(), id));
        return messages(referralId, id).get(0);
    }

    /** What was sent for a referral, the newest first, without the package itself. */
    public JsonNode messages(String referralId) {
        return messages(referralId, null);
    }

    private JsonNode messages(String referralId, UUID only) {
        String one = only == null ? "" : " AND id = ?";
        Object[] args = only == null ? new Object[] {referralId} : new Object[] {referralId, only};
        JsonNode found = records.json(database.inTransaction(db -> db.queryForObject("SELECT coalesce(jsonb_agg(to_jsonb(m) - 'package' "
                + "ORDER BY m.created_at DESC), '[]')::text FROM ehr.outbound_message m WHERE referral_order_id = ?" + one, String.class, args)));
        for (JsonNode m : found) {
            JsonNode parsed = parsed(m.path("answer").asText(""));
            if (parsed != null) {
                ((ObjectNode) m).set("answer", parsed);
            }
        }
        return found;
    }

    private ReferralRequest360x.Built build(String referralId, Instant now) {
        ObjectNode record = records.referral(referralId)
                .orElseThrow(() -> new BadDataException("There is no referral '" + referralId + "' in the practice's records."));
        return ReferralRequest360x.build(record, props.timeZone(), now);
    }

    /** What is kept of an answer: all but the FHIR content, which is on the bridge's FHIR server or in its file; or the start of one that is not JSON. */
    private String answer(String body) {
        JsonNode parsed = parsed(body);
        if (parsed != null) {
            ((ObjectNode) parsed).remove(List.of("bundle", "ode_response"));
            return parsed.toString();
        }
        String words = body.replace("\0", "");   // PostgreSQL text cannot hold it
        return words.length() > KEPT_WORDS ? words.substring(0, KEPT_WORDS) + "..." : words;
    }

    /** The JSON object in the text, or null. */
    private JsonNode parsed(String text) {
        try {
            JsonNode n = mapper.readTree(text);
            return n != null && n.isObject() ? n : null;
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /** A bridge that sends the token back must not get it stored or shown. */
    private static String without(String token, String text) {
        return blank(token) || text == null ? text : text.replace(token, "[token]");
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}

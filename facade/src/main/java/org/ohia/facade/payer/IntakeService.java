package org.ohia.facade.payer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.ohia.facade.clients.ClientEntry;
import org.ohia.facade.clients.ClientRegistry;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.common.UseCase;
import org.ohia.facade.config.FacadeProperties;
import org.ohia.facade.send.OutboundClient;
import org.ohia.facade.send.SsrfGuard;
import org.springframework.stereotype.Service;

/**
 * The BeneCare seat (UC03 interaction 3). In Connecticut HUSKY dental, BeneCare, the plan's administrator, takes a
 * prior authorization request in and ASSIGNS it; Gainwell, the state's fiscal agent, APPROVES it (owner, 2026-12-01).
 * The two have separate addresses on this server.
 *
 * <p>This seat decides nothing. It checks that the request is one for this plan, gives it an assignment number, writes
 * the assignment down and hands the request, unchanged, to Gainwell: to a registered tester that plays
 * {@code Organization/org-gainwell} for UC03 if there is one, otherwise to this server's own Gainwell seat.
 */
@Service
public class IntakeService {

    public static final String GAINWELL = "Organization/org-gainwell";

    /**
     * @param assignedTo "this server's Gainwell seat" or the registered tester the request was handed to
     * @param outcome    assigned (handed over and answered), rejected-by-gainwell or unreachable
     * @param recordId   the decision record on this server, when its own Gainwell seat decided
     */
    public record Assignment(String id, Instant at, String number, String requestId, String member, List<String> codes, String assignedTo, String outcome,
            int status, String recordId, String detail) {
    }

    /** What the submitter is told: Gainwell's answer, relayed. */
    public record Handed(Assignment assignment, String responseBundle) {
    }

    private final PriorAuthService gainwell;
    private final ClientRegistry registry;
    private final SsrfGuard guard;
    private final OutboundClient outbound;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final Path file;

    public IntakeService(PriorAuthService gainwell, ClientRegistry registry, SsrfGuard guard, OutboundClient outbound, ObjectMapper mapper, Clock clock,
            FacadeProperties props) {
        this.gainwell = gainwell;
        this.registry = registry;
        this.guard = guard;
        this.outbound = outbound;
        this.mapper = mapper;
        this.clock = clock;
        this.file = Path.of(props.dataDir()).resolve("log").resolve("benecare-assignments.jsonl");
    }

    /** A request posted to BeneCare by a practice. */
    public Handed assign(String body) {
        return assign(body, "partner", null);
    }

    /** @param local this server's own sample: its documents are taken from these files; null for a partner's request */
    public Handed assign(String body, String source, Map<String, byte[]> local) {
        JsonNode bundle;
        try {
            bundle = mapper.readTree(body);
        } catch (IOException e) {
            throw new BadDataException("The body is not valid JSON.");
        }
        JsonNode claim = null;
        JsonNode patient = null;
        for (JsonNode e : bundle == null ? mapper.createArrayNode() : bundle.path("entry")) {
            JsonNode r = e.path("resource");
            if (claim == null && "Claim".equals(r.path("resourceType").asText())) {
                claim = r;
            }
        }
        if (claim == null) {
            throw new BadDataException("Claim/$submit takes a FHIR Bundle with the Claim and the resources it refers to.");
        }
        List<String> codes = new ArrayList<>();
        claim.path("item").forEach(i -> codes.add(i.path("productOrService").path("coding").path(0).path("code").asText("")));
        if (PlanRule.forCodes(codes) != PlanRule.CTDHP) {
            throw new BadDataException("BeneCare takes in requests for the Connecticut HUSKY dental plan only (" + String.join(", ", PlanRule.CTDHP.codes())
                    + " on this server). This request names " + String.join(", ", codes) + ".");
        }
        String requestId = null;
        for (JsonNode i : claim.path("identifier")) {
            requestId = requestId == null ? i.path("value").asText(null) : requestId;
        }
        String member = claim.path("patient").path("display").asText(claim.path("patient").path("reference").asText(null));
        String id = UUID.randomUUID().toString();
        String number = "BC-ASSIGN-" + id.substring(0, 8).toUpperCase();
        Instant now = clock.instant();

        ClientEntry partner = registry.all().stream().filter(c -> c.organizationsByUseCase() != null && GAINWELL.equals(c.organizationsByUseCase().get(UseCase.UC03.id())))
                .findFirst().orElse(null);
        if (partner == null) {
            PriorAuthService.Result decided = gainwell.decideAssigned(body, source, local,
                    "Assigned by BeneCare, the plan's administrator (" + number + "), to Gainwell");
            Assignment a = new Assignment(id, now, number, requestId, member, codes, "this server's Gainwell seat", "assigned", 200, decided.id(), null);
            append(a);
            return new Handed(a, decided.responseBundle());
        }
        if (partner.allowedTargetPrefixes().isEmpty()) {
            throw new BadDataException("The tester registered as Gainwell has no allowed address to hand the request to.");
        }
        URI target = guard.validate(partner.allowedTargetPrefixes().get(0).replaceAll("/+$", "") + "/Claim/$submit");
        OutboundClient.Delivery d = outbound.post(target, body, null);
        String outcome = d.status() >= 200 && d.status() < 300 ? "assigned" : d.status() < 0 ? "unreachable" : "rejected-by-gainwell";
        Assignment a = new Assignment(id, now, number, requestId, member, codes, partner.clientId(), outcome, d.status(), null,
                d.error() != null ? d.error() : "assigned".equals(outcome) ? null : d.excerpt());
        append(a);
        return new Handed(a, "assigned".equals(outcome) ? relay(d.excerpt()) : null);
    }

    /** The partner's answer, when it arrived whole and is JSON; otherwise null (the caller says the answer could not be relayed). */
    private String relay(String excerpt) {
        try {
            return excerpt != null && mapper.readTree(excerpt).isObject() ? excerpt : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** Newest first. */
    public synchronized List<Assignment> recent(int limit) {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            List<Assignment> out = new ArrayList<>();
            for (int i = lines.size() - 1; i >= 0 && out.size() < limit; i--) {
                if (!lines.get(i).isBlank()) {
                    out.add(mapper.readValue(lines.get(i), Assignment.class));
                }
            }
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private synchronized void append(Assignment a) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, mapper.writeValueAsString(a) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

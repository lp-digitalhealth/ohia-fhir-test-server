package org.ohia.facade.payer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.config.PayerProperties;
import org.ohia.facade.seed.RemoteFetcher;
import org.springframework.stereotype.Service;

/**
 * Loads what the payer stub needs from the data repository at a PINNED commit: the documentation Questionnaire, and,
 * on request, the sample prior-authorization request with its supporting documents. Nothing here goes to HAPI.
 */
@Service
public class PayerSeedService {

    private static final int MAX_BYTES = 3_000_000;

    private final PayerProperties props;
    private final RemoteFetcher fetcher;
    private final PriorAuthStore store;
    private final PriorAuthService service;
    private final ObjectMapper mapper;
    private final IntakeService intake;

    public PayerSeedService(PayerProperties props, RemoteFetcher fetcher, PriorAuthStore store, PriorAuthService service, ObjectMapper mapper, IntakeService intake) {
        this.intake = intake;
        this.props = props;
        this.fetcher = fetcher;
        this.store = store;
        this.service = service;
        this.mapper = mapper;
    }

    private byte[] fetch(String path) {
        if (path == null || path.isBlank()) {
            throw new BadDataException("A payer data path is not configured (facade.payer).");
        }
        return fetcher.fetch(strip(props.dataBaseUrl()) + "/" + props.dataRef() + "/" + strip(path), MAX_BYTES);
    }

    /** A plan's Questionnaire, loaded on first need and kept. The second plan's published file has no url, so only its items are required. */
    public JsonNode questionnaire(PlanRule rule) {
        if (rule == PlanRule.DENTAQUEST) {
            return questionnaire();
        }
        byte[] bytes = store.questionnaire(rule.id()).orElseGet(() -> {
            byte[] fresh = fetch(props.ctdhpQuestionnaire());
            JsonNode q = parse(fresh, "The Questionnaire");
            if (!"Questionnaire".equals(q.path("resourceType").asText()) || !q.path("id").isTextual() || !q.path("item").isArray()) {
                throw new BadDataException("The configured file is not a Questionnaire with an id and items.");
            }
            store.saveQuestionnaire(rule.id(), props.dataRef(), fresh);
            return fresh;
        });
        return parse(bytes, "The stored Questionnaire");
    }

    /** The Questionnaire, loaded on first need and kept. */
    public JsonNode questionnaire() {
        byte[] bytes = store.questionnaire().orElseGet(() -> {
            byte[] fresh = fetch(props.questionnaire());
            JsonNode q = parse(fresh, "The Questionnaire");
            if (!"Questionnaire".equals(q.path("resourceType").asText()) || !q.path("url").isTextual() || !q.path("item").isArray()) {
                throw new BadDataException("The configured file is not a Questionnaire with a url and items.");
            }
            store.saveQuestionnaire(props.dataRef(), fresh);
            return fresh;
        });
        return parse(bytes, "The stored Questionnaire");
    }

    /**
     * Files this server's own sample request with the plan, as if Dr. Garcia's practice had submitted it. The sample
     * Bundle is the practice's cumulative interaction-2 Bundle; the request sent on is its Claim first, then everything
     * else, as a PAS request Bundle of type collection.
     */
    public PriorAuthService.Result loadSample() {
        return loadSample(PlanRule.DENTAQUEST);
    }

    public PriorAuthService.Result loadSample(PlanRule rule) {
        boolean first = rule == PlanRule.DENTAQUEST;
        JsonNode source = parse(fetch(first ? props.sampleBundle() : props.ctdhpSampleBundle()), "The sample Bundle");
        if (!"Bundle".equals(source.path("resourceType").asText()) || !source.path("entry").isArray()) {
            throw new BadDataException("The sample file is not a Bundle.");
        }
        ObjectNode request = mapper.createObjectNode();
        request.put("resourceType", "Bundle");
        request.put("type", "collection");
        ArrayNode entries = request.putArray("entry");
        for (JsonNode e : source.get("entry")) {
            if ("Claim".equals(e.path("resource").path("resourceType").asText())) {
                entries.addObject().set("resource", e.get("resource"));
            }
        }
        if (entries.isEmpty()) {
            throw new BadDataException("The sample Bundle holds no Claim.");
        }
        for (JsonNode e : source.get("entry")) {
            if (e.path("resource").isObject() && !"Claim".equals(e.path("resource").path("resourceType").asText())) {
                entries.addObject().set("resource", e.get("resource"));
            }
        }
        Map<String, byte[]> documents = new HashMap<>();
        (first ? props.samplePayloads() : props.ctdhpSamplePayloads()).forEach((entryId, path) -> documents.put(entryId, fetch(path)));
        questionnaire(rule);
        if (!first) {
            // the Connecticut sample goes the way a practice's request does: to BeneCare, which assigns it to Gainwell
            IntakeService.Handed handed = intake.assign(request.toString(), "sample", documents);
            if (handed.assignment().recordId() == null) {
                throw new BadDataException("The sample was assigned to the registered tester " + handed.assignment().assignedTo() + " (" + handed.assignment().outcome()
                        + "), so there is no decision on this server to show.");
            }
            return new PriorAuthService.Result(handed.assignment().recordId(), handed.responseBundle());
        }
        return service.submitSample(request.toString(), documents);
    }

    private JsonNode parse(byte[] bytes, String what) {
        try {
            return mapper.readTree(bytes);
        } catch (IOException e) {
            throw new BadDataException(what + " is not valid JSON.");
        }
    }

    private static String strip(String s) {
        String t = s;
        while (t.startsWith("/")) {
            t = t.substring(1);
        }
        while (t.endsWith("/")) {
            t = t.substring(0, t.length() - 1);
        }
        return t;
    }
}

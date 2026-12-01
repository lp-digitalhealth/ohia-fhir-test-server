package org.ohia.facade.payer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.ohia.facade.common.BadDataException;
import org.springframework.stereotype.Component;

/**
 * The payer stub's answer to a CDS Hooks {@code order-sign} call (Da Vinci CRD, UC07 interaction 2).
 *
 * <p>FIXED RULE, synthetic DentaQuest policy authored for the connectathon (plan decision F23): an order that carries
 * D3320, D2950 or D2740 needs prior authorization, with clinical notes and radiographs. Any other order gets no card.
 * The answer is a card for the person and, when the caller prefetched the member's Coverage, a system action that puts
 * the CRD coverage-information extension on each such order. Pure logic over the request: no state, no I/O.
 */
@Component
public class CoverageRequirements {

    public static final String SERVICE_ID = "dentaquest-d3320-d2950-d2740-pa-check";
    public static final Set<String> NEEDS_AUTHORIZATION = Set.of("D3320", "D2950", "D2740");
    public static final String QUESTIONNAIRE = "https://dentaquest.example.org/fhir/Questionnaire/questionnaire-dentaquest-d3320-d2950-d2740-pa-dtr";
    static final String CDT = "http://www.ada.org/cdt";
    static final String EXT = "http://hl7.org/fhir/us/davinci-crd/StructureDefinition/ext-coverage-information";

    private final ObjectMapper mapper;
    private final Clock clock;

    public CoverageRequirements(ObjectMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public ObjectNode discovery() {
        ObjectNode root = mapper.createObjectNode();
        ArrayNode services = root.putArray("services");
        ObjectNode s = services.addObject();
        s.put("hook", "order-sign");
        s.put("id", SERVICE_ID);
        s.put("title", "Prior authorization check: root canal, build-up, crown (synthetic DentaQuest policy)");
        s.put("description", "Returns a card if the order carries D3320, D2950 or D2740, which need prior authorization with clinical notes and radiographs. A fixed test rule, not a real plan's policy.");
        ObjectNode prefetch = s.putObject("prefetch");
        prefetch.put("coverage", "Coverage?patient={{context.patientId}}");
        ObjectNode ct = services.addObject();
        ct.put("hook", "order-sign");
        ct.put("id", PlanRule.CTDHP.serviceId());
        ct.put("title", "Prior authorization check: scaling and root planing (synthetic Connecticut HUSKY dental policy)");
        ct.put("description", "Returns a card if the order carries D4341, which needs prior authorization. Intake is by the plan's administrator and the decision by the state's fiscal agent; this server plays both. A fixed test rule, not a real plan's policy.");
        ct.putObject("prefetch").put("coverage", "Coverage?patient={{context.patientId}}");
        return root;
    }

    private static List<String> cdtCodes(JsonNode order) {
        List<String> out = new ArrayList<>();
        List<JsonNode> concepts = new ArrayList<>();
        concepts.add(order.path("code"));
        order.path("orderDetail").forEach(concepts::add);
        for (JsonNode c : concepts) {
            for (JsonNode coding : c.path("coding")) {
                if (CDT.equals(coding.path("system").asText())) {
                    out.add(coding.path("code").asText());
                }
            }
        }
        return out;
    }

    public ObjectNode evaluate(JsonNode request) {
        return evaluate(request, PlanRule.DENTAQUEST, QUESTIONNAIRE);
    }

    /** @param questionnaire the canonical (or address) of the documentation questionnaire the card points at */
    public ObjectNode evaluate(JsonNode request, PlanRule rule, String questionnaire) {
        if (request == null || !"order-sign".equals(request.path("hook").asText())) {
            throw new BadDataException("This service answers the order-sign hook only.");
        }
        JsonNode orders = request.path("context").path("draftOrders").path("entry");
        if (!orders.isArray() || orders.isEmpty()) {
            throw new BadDataException("context.draftOrders must be a Bundle with at least one order.");
        }
        Set<String> found = new TreeSet<>();
        List<JsonNode> affected = new ArrayList<>();
        for (JsonNode e : orders) {
            JsonNode order = e.path("resource");
            List<String> hit = cdtCodes(order).stream().filter(rule.codes()::contains).toList();
            if (!hit.isEmpty()) {
                found.addAll(hit);
                affected.add(order);
            }
        }
        ObjectNode out = mapper.createObjectNode();
        ArrayNode cards = out.putArray("cards");
        if (found.isEmpty()) {
            return out; // nothing to say: per CDS Hooks, an empty list of cards
        }
        ObjectNode card = cards.addObject();
        card.put("uuid", UUID.randomUUID().toString());
        card.put("summary", "Prior authorization required: " + String.join(", ", found));
        card.put("indicator", "warning");
        card.put("detail", "Prior authorization is required for " + String.join(", ", found) + " under this plan. Submit " + rule.documents() + " "
                + "with the request. Complete the documentation questionnaire: " + questionnaire + "\n\nSynthetic test policy; not a real plan's rule.");
        ObjectNode source = card.putObject("source");
        source.put("label", rule.label() + " (OHIA test server playing the plan)");

        JsonNode coverage = request.path("prefetch").path("coverage");
        JsonNode first = "Bundle".equals(coverage.path("resourceType").asText()) ? coverage.path("entry").path(0).path("resource") : coverage;
        if ("Coverage".equals(first.path("resourceType").asText()) && first.path("id").isTextual()) {
            ArrayNode actions = out.putArray("systemActions");
            for (JsonNode order : affected) {
                ObjectNode updated = order.deepCopy();
                ArrayNode ext = updated.withArray("extension");
                ObjectNode info = ext.addObject();
                info.put("url", EXT);
                ArrayNode parts = info.putArray("extension");
                parts.addObject().put("url", "coverage").putObject("valueReference").put("reference", "Coverage/" + first.get("id").asText());
                parts.addObject().put("url", "covered").put("valueCode", "covered");
                parts.addObject().put("url", "pa-needed").put("valueCode", "auth-needed");
                parts.addObject().put("url", "doc-needed").put("valueCode", "clinical");
                parts.addObject().put("url", "doc-purpose").put("valueCode", "withpa");
                parts.addObject().put("url", "questionnaire").put("valueCanonical", questionnaire);
                parts.addObject().put("url", "date").put("valueDate", LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC).toString());
                parts.addObject().put("url", "coverage-assertion-id").put("valueString", UUID.randomUUID().toString());
                ObjectNode action = actions.addObject();
                action.put("type", "update");
                action.put("description", "Record that prior authorization and clinical documentation are needed for this order");
                action.set("resource", updated);
            }
        } else {
            card.put("detail", card.get("detail").asText() + "\n\nNo Coverage was prefetched, so the order was not annotated (no system action).");
        }
        return out;
    }
}

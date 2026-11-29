package org.ohia.facade.receive;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.ohia.facade.arexclient.FhirRefs;

/**
 * Finds the provider-to-payer referral notification in a received payload. Per decision F17 the notification travels to
 * the same endpoint as the referral, so it arrives as a {@code Communication} inside the referral Bundle.
 *
 * <p>What counts as one (this server's own reading; no implementation guide defines it yet): a {@code Communication}
 * that is {@code basedOn} a {@code ServiceRequest} and has at least one {@code Organization} recipient. A note between
 * clinicians (recipient a practitioner or role) is not one.
 */
public final class PayerNotifications {

    private PayerNotifications() {
    }

    /**
     * One notification, as plain text for a list. Every value comes from the sender; none is trusted.
     *
     * @param referral the {@code ServiceRequest} it is about, as "ServiceRequest/id"
     */
    public record Notification(String communicationId, String status, String sent, String sender, String recipient, String patient,
            String text, String referral) {
    }

    public static List<Notification> find(List<JsonNode> resources) {
        Map<String, JsonNode> byRef = new HashMap<>();
        for (JsonNode r : resources) {
            byRef.put(r.path("resourceType").asText() + "/" + r.path("id").asText(), r);
        }
        List<Notification> out = new ArrayList<>();
        for (JsonNode c : resources) {
            if (!"Communication".equals(c.path("resourceType").asText())) {
                continue;
            }
            String referral = null;
            for (JsonNode b : c.path("basedOn")) {
                String ref = FhirRefs.normalize(b.path("reference").asText(null));
                if (ref != null && ref.startsWith("ServiceRequest/")) {
                    referral = ref;
                    break;
                }
            }
            JsonNode payer = null;
            for (JsonNode r : c.path("recipient")) {
                String ref = FhirRefs.normalize(r.path("reference").asText(null));
                if (ref != null && ref.startsWith("Organization/")) {
                    payer = r;
                    break;
                }
            }
            if (referral == null || payer == null) {
                continue;
            }
            List<String> texts = new ArrayList<>();
            for (JsonNode p : c.path("payload")) {
                if (p.path("contentString").isTextual()) {
                    texts.add(p.get("contentString").asText());
                }
            }
            out.add(new Notification(c.path("id").asText(null), c.path("status").asText(null), c.path("sent").asText(null),
                    name(c.path("sender"), byRef), name(payer, byRef), name(c.path("subject"), byRef), String.join(" ", texts), referral));
        }
        return out;
    }

    /** The reference's own display text, else the name of the resource it points at if the payload carries it, else the reference. */
    private static String name(JsonNode reference, Map<String, JsonNode> byRef) {
        if (reference == null || !reference.isObject()) {
            return null;
        }
        if (reference.path("display").isTextual() && !reference.get("display").asText().isBlank()) {
            return reference.get("display").asText();
        }
        String ref = FhirRefs.normalize(reference.path("reference").asText(null));
        JsonNode target = ref == null ? null : byRef.get(ref);
        if (target != null) {
            JsonNode n = target.path("name");
            if (n.isTextual()) {
                return n.asText();
            }
            JsonNode first = n.path(0);
            if (first.path("text").isTextual()) {
                return first.get("text").asText();
            }
            if (first.isObject()) {
                List<String> parts = new ArrayList<>();
                first.path("given").forEach(g -> parts.add(g.asText()));
                if (first.path("family").isTextual()) {
                    parts.add(first.get("family").asText());
                }
                if (!parts.isEmpty()) {
                    return String.join(" ", parts);
                }
            }
        }
        return ref;
    }
}

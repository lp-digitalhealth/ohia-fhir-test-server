package org.ohia.facade.provideraccess;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Who may see what at the Provider Access base. A practice sees a member's data only while that member is on the practice's
 * attribution list at the plan (a {@code Group} that carries the practice's NPI). Pure logic: no state, no I/O.
 *
 * <p>INTERIM: the caller names its own practice NPI in a request header. Nothing proves the caller is that practice; the
 * shared token is the only credential until SMART Backend Services exists. The rule below is therefore a model of the
 * attribution check, not a security boundary.
 */
public final class ProviderAccessRules {

    public static final String NPI_HEADER = "X-Requesting-Provider-NPI";
    public static final String NPI_SYSTEM = "http://hl7.org/fhir/sid/us-npi";
    public static final Set<String> TYPES = Set.of("Group", "Patient", "Coverage", "Organization", "Practitioner", "ExplanationOfBenefit");
    private static final Pattern NPI = Pattern.compile("[0-9]{10}");

    private ProviderAccessRules() {
    }

    public static boolean validNpi(String npi) {
        return npi != null && NPI.matcher(npi).matches();
    }

    public static boolean carriesNpi(JsonNode group, String npi) {
        for (JsonNode i : group.path("identifier")) {
            if (NPI_SYSTEM.equals(i.path("system").asText()) && npi.equals(i.path("value").asText())) {
                return true;
            }
        }
        return false;
    }

    /** "Patient/id" of every active member on a list that carries this NPI. */
    public static Set<String> members(List<JsonNode> resources, String npi) {
        Set<String> out = new HashSet<>();
        for (JsonNode r : resources) {
            if ("Group".equals(r.path("resourceType").asText()) && carriesNpi(r, npi)) {
                for (JsonNode m : r.path("member")) {
                    if (!m.path("inactive").asBoolean(false)) {
                        out.add(m.path("entity").path("reference").asText());
                    }
                }
            }
        }
        return out;
    }

    /**
     * Whether a practice may see one resource. Its own lists; its attributed members; their coverage and claims. The
     * organizations and clinicians those claims name are visible to any practice that has at least one attributed member.
     */
    public static boolean visible(JsonNode r, String npi, Set<String> members) {
        String id = r.path("id").asText();
        return switch (r.path("resourceType").asText()) {
            case "Group" -> carriesNpi(r, npi);
            case "Patient" -> members.contains("Patient/" + id);
            case "Coverage" -> members.contains(r.path("beneficiary").path("reference").asText());
            case "ExplanationOfBenefit" -> members.contains(r.path("patient").path("reference").asText());
            case "Organization", "Practitioner" -> !members.isEmpty();
            default -> false;
        };
    }
}

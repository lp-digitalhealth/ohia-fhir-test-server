package org.ohia.facade.provideraccess;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.config.ProviderAccessProperties;
import org.ohia.facade.seed.RemoteFetcher;
import org.springframework.stereotype.Service;

/**
 * Loads the payer's Provider Access data: one transaction Bundle of the data repository at a PINNED commit (UC07
 * interaction 2). The whole set is fetched and checked before anything is stored; a set that fails changes nothing.
 * Nothing here goes to HAPI.
 *
 * <p>The checks are consistency checks on the data, not profile validation. One of them is the rule that defines Provider
 * Access: the set must carry NO amounts (CMS-0057 excludes remittances and cost-sharing from what a provider receives).
 */
@Service
public class ProviderAccessSeedService {

    private static final int MAX_BYTES = 2_000_000;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9\\-.]{1,64}");
    private static final Pattern RELATIVE_REF = Pattern.compile("([A-Za-z]{1,40})/([A-Za-z0-9\\-.]{1,64})");
    private static final Set<String> MONEY = Set.of("amount", "total", "unitPrice", "net", "factor", "benefitBalance", "costToBeneficiary");

    public record SeedResult(String ref, int resources, Map<String, Integer> countsByType) {
    }

    private final ProviderAccessProperties props;
    private final RemoteFetcher fetcher;
    private final ProviderAccessStore store;
    private final ObjectMapper mapper;
    private final Clock clock;

    public ProviderAccessSeedService(ProviderAccessProperties props, RemoteFetcher fetcher, ProviderAccessStore store, ObjectMapper mapper, Clock clock) {
        this.props = props;
        this.fetcher = fetcher;
        this.store = store;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Loads the pinned commit, or {@code ref} when it is not null (the newest commit, see DataVersion). */
    public SeedResult seed(String ref) {
        String version = ref == null ? props.dataRef() : ref;
        if (props.bundle() == null || props.bundle().isBlank()) {
            throw new BadDataException("No Provider Access bundle is configured (facade.provider-access.bundle).");
        }
        byte[] bytes = fetcher.fetch(strip(props.dataBaseUrl()) + "/" + version + "/" + strip(props.bundle()), MAX_BYTES);
        JsonNode bundle;
        try {
            bundle = mapper.readTree(bytes);
        } catch (IOException e) {
            throw new BadDataException("The Provider Access bundle is not valid JSON.");
        }
        if (bundle == null || !"Bundle".equals(bundle.path("resourceType").asText()) || !bundle.path("entry").isArray() || bundle.get("entry").isEmpty()) {
            throw new BadDataException("The Provider Access file is not a FHIR Bundle with entries.");
        }
        List<JsonNode> resources = new ArrayList<>();
        bundle.get("entry").forEach(e -> resources.add(e.path("resource")));
        check(resources);
        store.replace(version, resources, clock.instant());
        Map<String, Integer> counts = new TreeMap<>();
        resources.forEach(r -> counts.merge(r.get("resourceType").asText(), 1, Integer::sum));
        return new SeedResult(version, resources.size(), counts);
    }

    static void check(List<JsonNode> resources) {
        Set<String> keys = new HashSet<>();
        for (JsonNode r : resources) {
            String type = r.path("resourceType").asText();
            String key = type + "/" + r.path("id").asText();
            if (!ProviderAccessRules.TYPES.contains(type)) {
                throw new BadDataException(key + ": this base does not serve " + type + " (Group, Patient, Coverage, Organization, Practitioner, ExplanationOfBenefit).");
            }
            if (!ID.matcher(r.path("id").asText("")).matches()) {
                throw new BadDataException("A " + type + " has no usable id (letters, digits, '-' and '.', at most 64).");
            }
            if (!keys.add(key)) {
                throw new BadDataException("The bundle carries " + key + " twice.");
            }
            if (r.path("meta").path("lastUpdated").asText("").isBlank()) {
                throw new BadDataException(key + " needs meta.lastUpdated.");
            }
            String money = firstAmount(r, "");
            if (money != null) {
                throw new BadDataException(key + " carries an amount at " + money + ". Provider Access data must carry no amounts.");
            }
            if ("ExplanationOfBenefit".equals(type)) {
                boolean basis = false;
                for (JsonNode p : r.path("meta").path("profile")) {
                    basis |= p.asText().contains("-Basis");
                }
                if (!basis) {
                    throw new BadDataException(key + " must declare a non-financial (Basis) claim profile.");
                }
            }
        }
        boolean list = false;
        for (JsonNode r : resources) {
            if ("Group".equals(r.path("resourceType").asText())) {
                boolean npi = false;
                for (JsonNode i : r.path("identifier")) {
                    npi |= ProviderAccessRules.NPI_SYSTEM.equals(i.path("system").asText()) && ProviderAccessRules.validNpi(i.path("value").asText());
                }
                if (!npi) {
                    throw new BadDataException("Group/" + r.path("id").asText() + " carries no practice NPI, so no practice could ever be matched to it.");
                }
                list |= !r.path("member").isEmpty();
            }
        }
        if (!list) {
            throw new BadDataException("The set holds no attribution list (Group) with a member: no practice would be entitled to anything.");
        }
        for (JsonNode r : resources) {
            List<String> refs = new ArrayList<>();
            collectReferences(r, refs);
            for (String ref : refs) {
                if (!RELATIVE_REF.matcher(ref).matches() || !keys.contains(ref)) {
                    throw new BadDataException(r.get("resourceType").asText() + "/" + r.get("id").asText() + " refers to '" + ref + "', which is not a Type/id inside the set.");
                }
            }
        }
    }

    /** The path of the first money-bearing element, or null. An object with a currency counts whatever it is called. */
    private static String firstAmount(JsonNode n, String path) {
        if (n.isObject()) {
            if (n.has("currency")) {
                return path;
            }
            var it = n.fields();
            while (it.hasNext()) {
                var e = it.next();
                if (MONEY.contains(e.getKey())) {
                    return path + "." + e.getKey();
                }
                String found = firstAmount(e.getValue(), path + "." + e.getKey());
                if (found != null) {
                    return found;
                }
            }
        } else if (n.isArray()) {
            for (JsonNode x : n) {
                String found = firstAmount(x, path);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void collectReferences(JsonNode n, List<String> out) {
        if (n.isObject()) {
            n.fields().forEachRemaining(e -> {
                if (e.getKey().equals("reference") && e.getValue().isTextual()) {
                    out.add(e.getValue().asText());
                } else {
                    collectReferences(e.getValue(), out);
                }
            });
        } else if (n.isArray()) {
            n.forEach(x -> collectReferences(x, out));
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

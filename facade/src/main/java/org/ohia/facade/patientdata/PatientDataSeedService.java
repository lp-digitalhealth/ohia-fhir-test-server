package org.ohia.facade.patientdata;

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
import org.ohia.facade.config.PatientDataProperties;
import org.ohia.facade.seed.RemoteFetcher;
import org.springframework.stereotype.Service;

/**
 * Loads the patient charts (US Core 6.1.0 profiled resources) from transaction Bundles in the data repository at a pinned
 * commit. Everything is fetched and checked first and only then stored, so a missing file, a resource of a type this base
 * does not serve, a missing profile, a dangling reference or a duplicate id changes nothing and the previous set stays.
 * Loading twice is harmless.
 *
 * <p>These are consistency checks on the data, not FHIR validation: the HL7 validator is the check for conformance.
 */
@Service
public class PatientDataSeedService {

    private static final int MAX_BYTES = 2_000_000;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9\\-.]{1,64}");
    private static final Pattern RELATIVE_REF = Pattern.compile("([A-Za-z]{1,40})/([A-Za-z0-9\\-.]{1,64})");

    public record SeedResult(String ref, int resources, Map<String, Integer> countsByType) {
    }

    private final PatientDataProperties props;
    private final RemoteFetcher fetcher;
    private final PatientDataStore store;
    private final ObjectMapper mapper;
    private final Clock clock;

    public PatientDataSeedService(PatientDataProperties props, RemoteFetcher fetcher, PatientDataStore store, ObjectMapper mapper, Clock clock) {
        this.props = props;
        this.fetcher = fetcher;
        this.store = store;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Loads the pinned commit, or {@code ref} when it is not null (the newest commit, see DataVersion). */
    public SeedResult seed(String ref) {
        String version = ref == null ? props.dataRef() : ref;
        if (props.files().isEmpty()) {
            throw new BadDataException("No patient-data files are configured (facade.patient-data.files).");
        }
        List<JsonNode> resources = new ArrayList<>();
        for (String path : props.files()) {
            String url = strip(props.dataBaseUrl()) + "/" + version + "/" + strip(path);
            JsonNode bundle = parse(fetcher.fetch(url, MAX_BYTES), path);
            if (!"Bundle".equals(bundle.path("resourceType").asText())) {
                throw new BadDataException(path + " is not a Bundle.");
            }
            for (JsonNode entry : bundle.path("entry")) {
                JsonNode r = entry.path("resource");
                validate(r, path);
                resources.add(r);
            }
        }
        checkSet(resources);
        store.replace(version, resources, clock.instant());
        Map<String, Integer> counts = new TreeMap<>();
        resources.forEach(r -> counts.merge(r.get("resourceType").asText(), 1, Integer::sum));
        return new SeedResult(version, resources.size(), counts);
    }

    private JsonNode parse(byte[] bytes, String path) {
        try {
            return mapper.readTree(bytes);
        } catch (IOException e) {
            throw new BadDataException(path + " is not valid JSON.");
        }
    }

    static void validate(JsonNode r, String where) {
        String type = r.path("resourceType").asText();
        if (!PatientDataSearch.TYPES.contains(type)) {
            throw new BadDataException(where + " holds a " + type + ", which this base does not serve.");
        }
        String id = r.path("id").asText("");
        if (!ID.matcher(id).matches()) {
            throw new BadDataException(where + " holds a " + type + " with no usable id (letters, digits, '-' and '.', at most 64).");
        }
        if (!r.path("meta").path("profile").isArray() || r.path("meta").path("profile").isEmpty()) {
            throw new BadDataException(type + "/" + id + " in " + where + " declares no profile (meta.profile).");
        }
    }

    /** Set-level rules: no duplicate Type/id, at least one Patient, and every reference is a relative Type/id inside the set. */
    static void checkSet(List<JsonNode> resources) {
        Set<String> keys = new HashSet<>();
        for (JsonNode r : resources) {
            String key = r.get("resourceType").asText() + "/" + r.get("id").asText();
            if (!keys.add(key)) {
                throw new BadDataException("Two entries carry the same resource " + key + ".");
            }
        }
        if (resources.stream().noneMatch(r -> "Patient".equals(r.get("resourceType").asText()))) {
            throw new BadDataException("The set holds no Patient: a patient app has nobody to find.");
        }
        for (JsonNode r : resources) {
            List<String> refs = new ArrayList<>();
            collectReferences(r, refs);
            for (String ref : refs) {
                if (!RELATIVE_REF.matcher(ref).matches() || !keys.contains(ref)) {
                    throw new BadDataException(r.get("resourceType").asText() + "/" + r.get("id").asText() + " refers to '" + ref
                            + "', which is not a Type/id inside the loaded set.");
                }
            }
        }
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

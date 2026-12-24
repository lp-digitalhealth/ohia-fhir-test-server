package org.ohia.facade.seed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.config.InteractionsProperties;
import org.ohia.facade.hapi.HapiClient;
import org.springframework.stereotype.Service;

/**
 * Loads a use case's interaction Bundles (UC05, UC08) into HAPI, in story order, so the record can be read at /fhir and the referral task
 * keeps its history. Every file is fetched and checked before the first one is sent.
 *
 * <p>One thing is changed on the way: a Subscription is stored with status {@code off}. The data's subscribers are
 * made-up addresses, and HAPI would call them on every load.
 */
@Service
public class InteractionsSeedService {

    private static final int MAX_BYTES = 2_000_000;

    /**
     * @param entries          entries in each interaction's Bundle
     * @param resources        different resources in the whole set
     * @param subscriptionsOff the Subscriptions that were stored switched off
     */
    public record SeedResult(String useCase, String ref, List<Integer> entries, int resources, List<String> subscriptionsOff) {
    }

    private final InteractionsProperties props;
    private final RemoteFetcher fetcher;
    private final HapiClient hapi;
    private final ObjectMapper mapper;

    public InteractionsSeedService(InteractionsProperties props, RemoteFetcher fetcher, HapiClient hapi, ObjectMapper mapper) {
        this.props = props;
        this.fetcher = fetcher;
        this.hapi = hapi;
        this.mapper = mapper;
    }

    /** Loads the pinned commit, or {@code version} when it is not null (the newest commit, see DataVersion). */
    public SeedResult seed(String useCase, String version) {
        String ref = version == null ? props.dataRef() : version;
        if (props.paths(useCase).isEmpty()) {
            throw new BadDataException("No files are configured for " + useCase + " (facade.interactions." + useCase + ").");
        }
        List<JsonNode> bundles = new ArrayList<>();
        List<Integer> entries = new ArrayList<>();
        Set<String> resources = new TreeSet<>();
        Set<String> off = new TreeSet<>();
        for (String path : props.paths(useCase)) {
            JsonNode bundle = read(path, fetcher.fetch(props.dataBaseUrl() + "/" + ref + "/" + path, MAX_BYTES));
            Set<String> here = new TreeSet<>();
            for (JsonNode e : bundle.get("entry")) {
                JsonNode r = e.path("resource");
                String name = r.path("resourceType").asText() + "/" + r.path("id").asText();
                if (!"PUT".equals(e.path("request").path("method").asText()) || !name.equals(e.path("request").path("url").asText())) {
                    throw new BadDataException(path + ": every entry must be a PUT of its own Type/id; " + name + " is not.");
                }
                if (!here.add(name)) {
                    throw new BadDataException(path + " holds " + name + " twice.");
                }
                if (name.startsWith("Subscription/")) {
                    ((ObjectNode) r).put("status", "off");
                    off.add(name);
                }
            }
            // each Bundle holds everything up to that point, so a missing resource means a wrong file or a wrong order
            if (!here.containsAll(resources)) {
                throw new BadDataException(path + " lacks resources of the interaction before it; the Bundles are cumulative and must be in story order.");
            }
            resources.addAll(here);
            entries.add(here.size());
            bundles.add(bundle);
        }
        for (JsonNode b : bundles) {
            hapi.postTransaction(b.toString());
        }
        return new SeedResult(useCase, ref, entries, resources.size(), List.copyOf(off));
    }

    private JsonNode read(String path, byte[] bytes) {
        JsonNode b;
        try {
            b = mapper.readTree(bytes);
        } catch (IOException e) {
            throw new BadDataException(path + " is not valid JSON.");
        }
        if (b == null || !"Bundle".equals(b.path("resourceType").asText()) || !"transaction".equals(b.path("type").asText())
                || !b.path("entry").isArray() || b.get("entry").isEmpty()) {
            throw new BadDataException(path + " is not a transaction Bundle with entries.");
        }
        return b;
    }
}

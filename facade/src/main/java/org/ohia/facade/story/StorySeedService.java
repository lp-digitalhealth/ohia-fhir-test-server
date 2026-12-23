package org.ohia.facade.story;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.config.StoryProperties;
import org.ohia.facade.seed.RemoteFetcher;
import org.springframework.stereotype.Service;

/**
 * Loads the UC03 story: the five cumulative interaction Bundles of the data repository at a PINNED commit. They are
 * shown on the page as a replay, for the physician and family seats, which this server cannot yet exchange with live.
 * Nothing here goes to HAPI. Every file is fetched and checked before anything is stored; one bad file changes nothing.
 */
@Service
public class StorySeedService {

    public static final String UC03 = "uc03";
    private static final int MAX_BYTES = 2_000_000;

    public record SeedResult(String useCase, String ref, List<Integer> entries) {
    }

    private final StoryProperties props;
    private final RemoteFetcher fetcher;
    private final StoryStore store;
    private final ObjectMapper mapper;
    private final Clock clock;

    public StorySeedService(StoryProperties props, RemoteFetcher fetcher, StoryStore store, ObjectMapper mapper, Clock clock) {
        this.props = props;
        this.fetcher = fetcher;
        this.store = store;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Loads the pinned commit, or {@code ref} when it is not null (the newest commit, see DataVersion). */
    public SeedResult seedUc03(String ref) {
        String version = ref == null ? props.dataRef() : ref;
        if (props.uc03Steps().isEmpty()) {
            throw new BadDataException("No UC03 story files are configured (facade.story.uc03-steps).");
        }
        List<byte[]> steps = new ArrayList<>();
        List<Integer> entries = new ArrayList<>();
        int previous = 0;
        for (String path : props.uc03Steps()) {
            byte[] bytes = fetcher.fetch(strip(props.dataBaseUrl()) + "/" + version + "/" + strip(path), MAX_BYTES);
            JsonNode bundle;
            try {
                bundle = mapper.readTree(bytes);
            } catch (IOException e) {
                throw new BadDataException(path + " is not valid JSON.");
            }
            if (bundle == null || !"Bundle".equals(bundle.path("resourceType").asText()) || !bundle.path("entry").isArray() || bundle.get("entry").isEmpty()) {
                throw new BadDataException(path + " is not a FHIR Bundle with entries.");
            }
            int patients = 0;
            for (JsonNode e : bundle.get("entry")) {
                patients += "Patient".equals(e.path("resource").path("resourceType").asText()) ? 1 : 0;
            }
            if (patients != 1) {
                throw new BadDataException(path + " should carry exactly one Patient; it has " + patients + ".");
            }
            // each step holds everything up to that point in the story, so it can never be smaller than the one before
            if (bundle.get("entry").size() < previous) {
                throw new BadDataException(path + " has fewer entries than the step before it; the steps are cumulative and must be in story order.");
            }
            previous = bundle.get("entry").size();
            steps.add(bytes);
            entries.add(previous);
        }
        store.replace(UC03, version, steps, entries, clock.instant());
        return new SeedResult(UC03, version, entries);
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

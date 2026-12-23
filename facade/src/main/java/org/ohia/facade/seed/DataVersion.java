package org.ohia.facade.seed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.common.UpstreamException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Which version of the test data a load uses. The default is the commit pinned in application.yml. An organizer can
 * ask for {@code data=latest} to try the newest commit on the data repository's main branch before it is pinned.
 *
 * <p>The newest commit is looked up here, never named by the caller: a caller-chosen commit could come from any fork.
 */
@Component
public class DataVersion {

    private final RemoteFetcher fetcher;
    private final ObjectMapper mapper;
    private final String latestUrl;

    public DataVersion(RemoteFetcher fetcher, ObjectMapper mapper, @Value("${facade.seed.latest-url}") String latestUrl) {
        this.fetcher = fetcher;
        this.mapper = mapper;
        this.latestUrl = latestUrl;
    }

    /** @return the commit to load, or null for the pinned one */
    public String choose(String requested) {
        if (requested == null || requested.isBlank() || "pinned".equals(requested)) {
            return null;
        }
        if (!"latest".equals(requested)) {
            throw new BadDataException("data must be 'pinned' (the default) or 'latest'.");
        }
        JsonNode answer;
        try {
            answer = mapper.readTree(fetcher.fetch(latestUrl, 100_000));
        } catch (IOException e) {
            throw new UpstreamException(502, "The answer to 'which is the newest test data' is not valid JSON.");
        }
        String sha = answer.path("object").path("sha").asText();
        if (!sha.matches("[0-9a-f]{40}")) {
            throw new UpstreamException(502, "The answer to 'which is the newest test data' names no commit.");
        }
        return sha;
    }
}

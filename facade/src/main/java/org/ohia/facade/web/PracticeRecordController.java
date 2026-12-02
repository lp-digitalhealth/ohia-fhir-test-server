package org.ohia.facade.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.config.FacadeProperties;
import org.ohia.facade.config.PracticeRecordProperties;
import org.ohia.facade.seed.RemoteFetcher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The treating practice's own record of the UC07 visit: the eligibility re-check, the guardian's consent and both
 * claims (interactions 3 and 5). No partner sends this; it is the practice's internal side of the story, shown by the
 * page's front desk and billing views. Read from the pinned data commit on first use, then kept on the data volume.
 * Behind the shared token like the rest of /ode/**.
 */
@RestController
public class PracticeRecordController {

    private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");

    private final PracticeRecordProperties props;
    private final RemoteFetcher fetcher;
    private final ObjectMapper mapper;
    private final Path folder;
    private final org.ohia.facade.config.StoryProperties story;

    public PracticeRecordController(PracticeRecordProperties props, RemoteFetcher fetcher, ObjectMapper mapper, FacadeProperties facade,
            org.ohia.facade.config.StoryProperties story) {
        this.story = story;
        this.props = props;
        this.fetcher = fetcher;
        this.mapper = mapper;
        this.folder = Path.of(facade.dataDir()).resolve("practice-record");
    }

    @GetMapping("/ode/practice/uc07/record")
    public synchronized ResponseEntity<byte[]> record() {
        return serve("uc07", props.dataBaseUrl(), props.dataRef(), props.bundle());
    }

    /**
     * The dental practice's own record of the UC03 treatment visit (interaction 3: the treatment order, the prior
     * authorization request and its answer), from the story data's pinned commit.
     */
    @GetMapping("/ode/practice/uc03/record")
    public synchronized ResponseEntity<byte[]> uc03Record() {
        return serve("uc03", story.dataBaseUrl(), story.dataRef(), story.uc03Steps().size() >= 3 ? story.uc03Steps().get(2) : null);
    }

    private ResponseEntity<byte[]> serve(String useCase, String dataBaseUrl, String dataRef, String bundle) {
        if (bundle == null || bundle.isBlank() || dataRef == null || !dataRef.matches("[A-Za-z0-9]{1,64}")) {
            throw new BadDataException("The practice record for " + useCase + " is not configured.");
        }
        Path file = folder.resolve(useCase + "-" + dataRef + ".json");
        try {
            byte[] bytes;
            if (Files.isRegularFile(file)) {
                bytes = Files.readAllBytes(file);
            } else {
                String base = dataBaseUrl.replaceAll("/+$", "");
                bytes = fetcher.fetch(base + "/" + dataRef + "/" + bundle.replaceAll("^/+", ""), 3_000_000);
                JsonNode b = mapper.readTree(bytes);
                if (!"Bundle".equals(b.path("resourceType").asText()) || !b.path("entry").isArray()) {
                    throw new BadDataException("The practice record file is not a Bundle.");
                }
                Files.createDirectories(folder);
                Files.write(file, bytes);
            }
            return ResponseEntity.ok().contentType(FHIR_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").header("X-Content-Type-Options", "nosniff")
                    .header("X-Data-Ref", dataRef).body(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

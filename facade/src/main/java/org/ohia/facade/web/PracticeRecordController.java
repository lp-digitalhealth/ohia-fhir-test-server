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

    public PracticeRecordController(PracticeRecordProperties props, RemoteFetcher fetcher, ObjectMapper mapper, FacadeProperties facade) {
        this.props = props;
        this.fetcher = fetcher;
        this.mapper = mapper;
        this.folder = Path.of(facade.dataDir()).resolve("practice-record");
    }

    @GetMapping("/ode/practice/uc07/record")
    public synchronized ResponseEntity<byte[]> record() {
        if (props.bundle() == null || props.bundle().isBlank() || props.dataRef() == null || !props.dataRef().matches("[A-Za-z0-9]{1,64}")) {
            throw new BadDataException("The practice record is not configured (facade.practice-record).");
        }
        Path file = folder.resolve("uc07-" + props.dataRef() + ".json");
        try {
            byte[] bytes;
            if (Files.isRegularFile(file)) {
                bytes = Files.readAllBytes(file);
            } else {
                String base = props.dataBaseUrl().replaceAll("/+$", "");
                bytes = fetcher.fetch(base + "/" + props.dataRef() + "/" + props.bundle().replaceAll("^/+", ""), 3_000_000);
                JsonNode b = mapper.readTree(bytes);
                if (!"Bundle".equals(b.path("resourceType").asText()) || !b.path("entry").isArray()) {
                    throw new BadDataException("The practice record file is not a Bundle.");
                }
                Files.createDirectories(folder);
                Files.write(file, bytes);
            }
            return ResponseEntity.ok().contentType(FHIR_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").header("X-Content-Type-Options", "nosniff")
                    .header("X-Data-Ref", props.dataRef()).body(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

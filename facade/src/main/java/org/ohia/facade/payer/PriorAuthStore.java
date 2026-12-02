package org.ohia.facade.payer;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.ohia.facade.config.FacadeProperties;
import org.springframework.stereotype.Component;

/**
 * The payer stub's own files under the facade's data folder: the documentation Questionnaire, and one folder per
 * prior-authorization request (its record, the request Bundle exactly as received, the response sent, and the supporting
 * documents retrieved). Ids that reach the file system are checked first.
 */
@Component
public class PriorAuthStore {

    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    /** One supporting document. {@code viewable} is true only for saved bytes that really are a JPEG or PNG. */
    public record Document(String entryId, String fileKey, String title, String declaredContentType, long declaredSize, String declaredSha256,
            String status, long bytes, String sha256, String sniffedType, boolean viewable, boolean text) {
    }

    /**
     * One request as the plan holds it.
     *
     * @param source     {@code partner} (posted to Claim/$submit) or {@code sample} (this server's own, loaded by an organizer)
     * @param documents  the supporting documents named by the request's ARex manifest, and how retrieving each went
     * @param state      {@code pending} while documents are still being retrieved, then {@code complete}
     * @param notes      plain statements about this request (for example that the documents could not be retrieved)
     */
    public record Record(String id, Instant receivedAt, String source, String requestId, String member, List<String> memberIds, String practice,
            String practiceNpi, List<String> codes, String outcome, String disposition, String preAuthRef, String validFrom, String validTo,
            List<Document> documents, String state, List<String> notes, String plan, List<String> hops) {

        /** A record written before a second plan existed: DentaQuest, one hop. */
        public Record(String id, Instant receivedAt, String source, String requestId, String member, List<String> memberIds, String practice,
                String practiceNpi, List<String> codes, String outcome, String disposition, String preAuthRef, String validFrom, String validTo,
                List<Document> documents, String state, List<String> notes) {
            this(id, receivedAt, source, requestId, member, memberIds, practice, practiceNpi, codes, outcome, disposition, preAuthRef, validFrom, validTo,
                    documents, state, notes, null, null);
        }

        public Record {
            plan = plan == null ? PlanRule.DENTAQUEST.id() : plan;
            hops = hops == null ? PlanRule.DENTAQUEST.hops() : List.copyOf(hops);
        }
    }

    private final Path root;
    private final ObjectMapper mapper;

    public PriorAuthStore(FacadeProperties props, ObjectMapper mapper) {
        this.root = Path.of(props.dataDir()).resolve("payer");
        this.mapper = mapper;
    }

    public static boolean validKey(String key) {
        return key != null && KEY.matcher(key).matches();
    }

    private Path dir(String id) {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Unsafe prior-authorization id");
        }
        return root.resolve("pa").resolve(id);
    }

    public void save(Record record) {
        try {
            write(dir(record.id()).resolve("record.json"), mapper.writeValueAsBytes(record));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void saveFile(String id, String name, byte[] bytes) {
        if (!validKey(name)) {
            throw new IllegalArgumentException("Unsafe file name");
        }
        write(dir(id).resolve(name), bytes);
    }

    public Optional<byte[]> file(String id, String name) {
        if (id == null || !ID.matcher(id).matches() || !validKey(name)) {
            return Optional.empty();
        }
        Path f = dir(id).resolve(name);
        try {
            return Files.isRegularFile(f) ? Optional.of(Files.readAllBytes(f)) : Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Optional<Record> load(String id) {
        return file(id, "record.json").map(b -> {
            try {
                return mapper.readValue(b, Record.class);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /** Newest first. */
    public List<Record> recent(int limit) {
        Path pa = root.resolve("pa");
        if (!Files.isDirectory(pa)) {
            return List.of();
        }
        try (Stream<Path> dirs = Files.list(pa)) {
            List<Record> all = new ArrayList<>();
            for (Path d : (Iterable<Path>) dirs.filter(Files::isDirectory)::iterator) {
                load(d.getFileName().toString()).ifPresent(all::add);
            }
            all.sort(Comparator.comparing(Record::receivedAt).reversed());
            return all.size() > limit ? all.subList(0, limit) : all;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void saveQuestionnaire(String ref, byte[] json) {
        write(root.resolve("questionnaire.json"), json);
        write(root.resolve("questionnaire.ref"), ref.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public void saveQuestionnaire(String plan, String ref, byte[] json) {
        if (PlanRule.DENTAQUEST.id().equals(plan)) {
            saveQuestionnaire(ref, json);
        } else {
            write(root.resolve("questionnaire-" + plan + ".json"), json);
        }
    }

    public Optional<byte[]> questionnaire(String plan) {
        return read(root.resolve(PlanRule.DENTAQUEST.id().equals(plan) ? "questionnaire.json" : "questionnaire-" + plan + ".json"));
    }

    public Optional<byte[]> questionnaire() {
        return read(root.resolve("questionnaire.json"));
    }

    private Optional<byte[]> read(Path f) {
        try {
            return Files.isRegularFile(f) ? Optional.of(Files.readAllBytes(f)) : Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path target, byte[] data) {
        try {
            Files.createDirectories(target.getParent());
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            Files.write(tmp, data);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

package org.ohia.facade.story;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.ohia.facade.config.FacadeProperties;
import org.springframework.stereotype.Component;

/**
 * The replayed story of one use case, kept under the facade's data folder so it survives a restart: an index file and
 * one file per step. A new set is written into a fresh folder and swapped in whole, so a reader never sees half of one.
 */
@Component
public class StoryStore {

    /** What is loaded: the pinned data commit, when, and how many entries each step's Bundle has. */
    public record Index(String ref, Instant loadedAt, List<Integer> entries) {
    }

    private final Path root;
    private final ObjectMapper mapper;

    public StoryStore(FacadeProperties props, ObjectMapper mapper) {
        this.root = Path.of(props.dataDir()).resolve("story");
        this.mapper = mapper;
    }

    public synchronized Optional<Index> index(String useCase) {
        Path f = dir(useCase).resolve("index.json");
        if (!Files.isRegularFile(f)) {
            return Optional.empty();
        }
        try {
            JsonNode n = mapper.readTree(f.toFile());
            List<Integer> entries = new ArrayList<>();
            n.path("entries").forEach(e -> entries.add(e.asInt()));
            return Optional.of(new Index(n.path("ref").asText(""), Instant.parse(n.path("loadedAt").asText()), entries));
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("The saved story index " + f + " cannot be read: " + e.getMessage(), e);
        }
    }

    /** Step numbers start at 1. Empty if nothing is loaded or there is no such step. */
    public synchronized Optional<byte[]> step(String useCase, int number) {
        Path f = dir(useCase).resolve("step-" + number + ".json");
        try {
            return number >= 1 && number <= 99 && Files.isRegularFile(f) ? Optional.of(Files.readAllBytes(f)) : Optional.empty();
        } catch (IOException e) {
            throw new IllegalStateException("The saved story step " + f + " cannot be read: " + e.getMessage(), e);
        }
    }

    public synchronized void replace(String useCase, String ref, List<byte[]> steps, List<Integer> entries, Instant at) {
        Path target = dir(useCase);
        Path fresh = root.resolve(useCase + ".new");
        Path old = root.resolve(useCase + ".old");
        try {
            deleteTree(fresh);
            Files.createDirectories(fresh);
            for (int i = 0; i < steps.size(); i++) {
                Files.write(fresh.resolve("step-" + (i + 1) + ".json"), steps.get(i));
            }
            ObjectNode index = mapper.createObjectNode();
            index.put("ref", ref);
            index.put("loadedAt", at.toString());
            entries.forEach(index.withArray("entries")::add);
            Files.write(fresh.resolve("index.json"), mapper.writeValueAsBytes(index));
            deleteTree(old);
            if (Files.exists(target)) {
                Files.move(target, old, StandardCopyOption.ATOMIC_MOVE);
            }
            Files.move(fresh, target, StandardCopyOption.ATOMIC_MOVE);
            deleteTree(old);
        } catch (IOException e) {
            throw new IllegalStateException("The story could not be saved: " + e.getMessage(), e);
        }
    }

    /** {@code useCase} is never caller text: the controller passes a fixed id. Checked anyway, because it becomes a folder name. */
    private Path dir(String useCase) {
        if (useCase == null || !useCase.matches("[a-z0-9]{1,16}")) {
            throw new IllegalArgumentException("Unsafe use case id");
        }
        return root.resolve(useCase);
    }

    private static void deleteTree(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (var walk = Files.walk(p)) {
            for (Path f : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(f);
            }
        }
    }
}

package org.ohia.facade.seed;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.ohia.facade.common.UseCase;
import org.ohia.facade.config.FacadeProperties;
import org.springframework.stereotype.Component;

/**
 * The facade's own files: one package index per use case, and the original ARex payload bytes. Payloads are
 * kept in one folder keyed by entry id; the two use cases' entry ids differ (radiograph-*, photo-*).
 */
@Component
public class PackageStore {

    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9\\-.]{0,63}");

    private final Path root;
    private final ObjectMapper mapper;

    public PackageStore(FacadeProperties props, ObjectMapper mapper) {
        this.root = Path.of(props.dataDir());
        this.mapper = mapper;
    }

    private Path indexFile(UseCase useCase) {
        return root.resolve("package").resolve(useCase.id() + "-i1.json");
    }

    private Path payloadFile(String entryId) {
        if (!SAFE_NAME.matcher(entryId).matches()) {
            throw new IllegalArgumentException("Unsafe payload name: " + entryId);
        }
        return root.resolve("arex-payloads").resolve(entryId + ".bin");
    }

    /** Writes the payloads first and the index last, each through a temp file and an atomic move. */
    public void save(PackageIndex index, Map<String, byte[]> payloadsByEntryId) {
        save(UseCase.UC07, index, payloadsByEntryId);
    }

    public void save(UseCase useCase, PackageIndex index, Map<String, byte[]> payloadsByEntryId) {
        save(useCase, index, payloadsByEntryId, null);
    }

    /**
     * @param bundle the package Bundle exactly as fetched. It is this server's OWN copy of the prepared referral: sends
     *               and samples are built from it, never from what the shared HAPI store happens to hold. Use cases
     *               share resource ids (UC07 and UC04a both have ServiceRequest/servicerequest-referral), and anything a
     *               partner posts lands in the same store, so a resource read back from HAPI can be another use case's.
     */
    public void save(UseCase useCase, PackageIndex index, Map<String, byte[]> payloadsByEntryId, byte[] bundle) {
        try {
            Files.createDirectories(root.resolve("package"));
            Files.createDirectories(root.resolve("arex-payloads"));
            for (Map.Entry<String, byte[]> p : payloadsByEntryId.entrySet()) {
                writeAtomic(payloadFile(p.getKey()), p.getValue());
            }
            if (bundle != null) {
                writeAtomic(bundleFile(useCase), bundle);
            }
            writeAtomic(indexFile(useCase), mapper.writeValueAsBytes(index));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Optional<PackageIndex> load() {
        return load(UseCase.UC07);
    }

    /**
     * What was seeded. A package seeded by a build that kept no copy of the Bundle counts as NOT seeded, so it is
     * fetched again rather than read back from HAPI.
     */
    public Optional<PackageIndex> load(UseCase useCase) {
        Path f = indexFile(useCase);
        if (!Files.isRegularFile(f) || !Files.isRegularFile(bundleFile(useCase))) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readValue(f.toFile(), PackageIndex.class));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** This server's own copy of the seeded package Bundle. */
    public Optional<byte[]> bundle(UseCase useCase) {
        try {
            Path f = bundleFile(useCase);
            return Files.isRegularFile(f) ? Optional.of(Files.readAllBytes(f)) : Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Path bundleFile(UseCase useCase) {
        return root.resolve("package").resolve(useCase.id() + "-i1-bundle.json");
    }

    public Optional<byte[]> payload(String entryId) {
        try {
            Path f = payloadFile(entryId);
            return Files.isRegularFile(f) ? Optional.of(Files.readAllBytes(f)) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void writeAtomic(Path target, byte[] data) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, data);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}

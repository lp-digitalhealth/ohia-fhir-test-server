package org.ohia.facade.hie;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.ohia.facade.config.FacadeProperties;
import org.springframework.stereotype.Component;

/** The HIE seat's custody log: one line per Bundle it was handed, on the data volume. Append-only JSON lines. */
@Component
public class HieStore {

    /**
     * @param sender       the organization the Bundle came from, as the Bundle itself says (not proven)
     * @param recipient    the organization it was for
     * @param kind         what was routed: "referral", "records" or "summary"
     * @param deliveredTo  "this server" or the registered tester it was posted to; null when it was not passed on
     * @param outcome      delivered, rejected-by-recipient, unreachable or no-route
     * @param receiptId    the receipt on this server's receiving side, when it was delivered here
     * @param what         the resource this route delivered (the referral, the records Bundle or the summary); null in records written before this was kept
     */
    public record Route(String id, Instant receivedAt, Instant forwardedAt, String hub, String kind, String referralId, String sender,
            String senderName, String recipient, String recipientName, int entries, String deliveredTo, String outcome, int recipientStatus,
            String detail, String receiptId, String what) {
    }

    private final Path file;
    private final ObjectMapper mapper;

    public HieStore(FacadeProperties props, ObjectMapper mapper) {
        this.file = Path.of(props.dataDir()).resolve("log").resolve("hie-routes.jsonl");
        this.mapper = mapper;
    }

    public synchronized void append(Route route) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, mapper.writeValueAsString(route) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Newest first. */
    public synchronized List<Route> recent(int limit) {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            List<Route> out = new ArrayList<>();
            for (int i = lines.size() - 1; i >= 0 && out.size() < limit; i--) {
                if (!lines.get(i).isBlank()) {
                    out.add(mapper.readValue(lines.get(i), Route.class));
                }
            }
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

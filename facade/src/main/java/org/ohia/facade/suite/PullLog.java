package org.ohia.facade.suite;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.ohia.facade.config.FacadeProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;

/**
 * What testers asked this server's image (ARex) endpoints for, kept so the sending tests can say whether a recipient
 * really collected the images of a referral it was sent. Append-only JSON lines on the data volume. No token, key or
 * assertion is ever written here.
 */
@Component
public class PullLog {

    public static final String TOKEN = "token";
    public static final String MANIFEST = "manifest";
    public static final String OBJECT = "object";

    /**
     * @param clientId   the registered tester, when the request proved who it was; for a refused token request, the
     *                   name the request CLAIMED (unverified), or null
     * @param verified   false when clientId is only a claim
     * @param entryId    the image, for an object request
     * @param status     the HTTP status this server answered with
     */
    public record Event(Instant at, String kind, String clientId, boolean verified, String manifestId, String entryId,
            int status, String detail) {
    }

    private final Path file;
    private final ObjectMapper mapper;
    private final Clock clock;

    public PullLog(FacadeProperties props, ObjectMapper mapper, Clock clock) {
        this.file = Path.of(props.dataDir()).resolve("log").resolve("pulls.jsonl");
        this.mapper = mapper;
        this.clock = clock;
    }

    /** A request with a valid access token: who it is and which manifest it is for are known. */
    public void served(String kind, String clientId, String manifestId, String entryId, int status) {
        append(new Event(clock.instant(), kind, clientId, true, manifestId, entryId, status, null));
    }

    public void tokenIssued(String clientId, String manifestId) {
        append(new Event(clock.instant(), TOKEN, clientId, true, manifestId, null, 200, null));
    }

    /**
     * A refused token request. Who sent it is not proven, so the client and manifest are read from the request as
     * claims only, to let an organizer see which tester was probably trying.
     */
    public void tokenRefused(MultiValueMap<String, String> form, int status, String error) {
        append(new Event(clock.instant(), TOKEN, claimedClient(form.getFirst("client_assertion")), false,
                claimedManifest(form.getFirst("authorization_details")), null, status, cap(error)));
    }

    public synchronized List<Event> all() {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            List<Event> out = new ArrayList<>();
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) {
                    out.add(mapper.readValue(line, Event.class));
                }
            }
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private synchronized void append(Event event) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, mapper.writeValueAsString(event) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException e) {
            // The log is evidence for the tests, not part of serving the request: never fail a pull because of it.
        }
    }

    private static String claimedClient(String assertion) {
        if (assertion == null || assertion.length() > 8192) {
            return null;
        }
        try {
            return cap(SignedJWT.parse(assertion).getJWTClaimsSet().getIssuer());
        } catch (Exception e) {
            return null;
        }
    }

    private String claimedManifest(String details) {
        if (details == null || details.length() > 4096) {
            return null;
        }
        try {
            JsonNode n = mapper.readTree(details);
            return n.isArray() && n.size() > 0 ? cap(n.get(0).path("manifest").asText(null)) : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static String cap(String s) {
        if (s == null) {
            return null;
        }
        String clean = s.replaceAll("\\p{Cntrl}", " ");
        return clean.length() > 120 ? clean.substring(0, 120) : clean;
    }
}

package org.ohia.facade.seed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import org.ohia.facade.common.NotSeededException;
import org.ohia.facade.common.UseCase;
import org.ohia.facade.common.UpstreamException;
import org.springframework.stereotype.Service;

/**
 * The prepared referral of a use case, as a transaction Bundle, from this server's OWN copy of the seeded package.
 *
 * <p>It used to be read back out of HAPI, resource by resource. That was wrong on a shared server: use cases share
 * resource ids (UC07 and UC04a both have {@code ServiceRequest/servicerequest-referral}) and everything a partner posts
 * is stored in the same HAPI, so a read-back could return another use case's resource. Found on the live server on
 * 2026-12-02: a UC07 sample carried UC04a's referral id. HAPI is still loaded at seed time, so the package can be read
 * over the FHIR API, but it is no longer where a send or a sample comes from.
 */
@Service
public class PackageReader {

    private final PackageStore store;
    private final ObjectMapper mapper;

    public PackageReader(PackageStore store, ObjectMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    public ObjectNode readBundle() {
        return readBundle(UseCase.UC07);
    }

    public ObjectNode readBundle(UseCase useCase) {
        PackageIndex index = store.load(useCase).orElseThrow(() -> new NotSeededException(useCase));
        byte[] stored = store.bundle(useCase).orElseThrow(() -> new NotSeededException(useCase));
        JsonNode authored;
        try {
            authored = mapper.readTree(stored);
        } catch (IOException e) {
            throw new UpstreamException("The stored package for " + useCase.id() + " is not valid JSON: " + e.getMessage(), e);
        }
        java.util.Map<String, JsonNode> byKey = new java.util.HashMap<>();
        for (JsonNode e : authored.path("entry")) {
            JsonNode r = e.path("resource");
            byKey.put(r.path("resourceType").asText() + "/" + r.path("id").asText(), r);
        }
        ObjectNode bundle = mapper.createObjectNode();
        bundle.put("resourceType", "Bundle");
        bundle.put("type", "transaction");
        ArrayNode entries = bundle.putArray("entry");
        for (PackageIndex.Res r : index.resources()) {
            JsonNode resource = byKey.get(r.type() + "/" + r.id());
            if (!(resource instanceof ObjectNode)) {
                throw new UpstreamException(500, "The stored package for " + useCase.id() + " has no " + r.type() + "/" + r.id()
                        + ". Re-seed with POST /ode/admin/seed?useCase=" + useCase.id() + ".");
            }
            ObjectNode entry = entries.addObject();
            if (r.fullUrl() != null) {
                entry.put("fullUrl", r.fullUrl());
            }
            entry.set("resource", resource.deepCopy());
            ObjectNode request = entry.putObject("request");
            request.put("method", "PUT");
            request.put("url", r.type() + "/" + r.id());
        }
        return bundle;
    }

    /** HAPI stamps versionId and lastUpdated; they are the server's, not part of the authored data. */
    static void stripServerMeta(ObjectNode resource) {
        JsonNode meta = resource.get("meta");
        if (meta instanceof ObjectNode m) {
            m.remove("versionId");
            m.remove("lastUpdated");
            if (m.isEmpty()) {
                resource.remove("meta");
            }
        }
    }
}

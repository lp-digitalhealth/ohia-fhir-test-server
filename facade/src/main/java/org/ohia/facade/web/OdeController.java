package org.ohia.facade.web;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.ohia.facade.common.UseCase;
import org.ohia.facade.seed.DataVersion;
import org.ohia.facade.seed.InteractionsSeedService;
import org.ohia.facade.seed.PackageIndex;
import org.ohia.facade.seed.PackageReader;
import org.ohia.facade.seed.PackageStore;
import org.ohia.facade.seed.SeedService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Organizer endpoints. All of /ode/** requires the shared S1 token (see OdeTokenFilter). */
@RestController
@RequestMapping("/ode")
public class OdeController {

    private final SeedService seedService;
    private final InteractionsSeedService interactions;
    private final DataVersion dataVersion;
    private final PackageReader reader;
    private final PackageStore store;

    public OdeController(SeedService seedService, InteractionsSeedService interactions, DataVersion dataVersion, PackageReader reader, PackageStore store) {
        this.seedService = seedService;
        this.interactions = interactions;
        this.dataVersion = dataVersion;
        this.reader = reader;
        this.store = store;
    }

    /** Loads (or reloads) a use case's pinned interaction-1 package into HAPI (UC07 unless useCase=uc04a), or the newest with data=latest. Idempotent. */
    @PostMapping("/admin/seed")
    public SeedService.SeedResult seed(@RequestParam(required = false) String useCase, @RequestParam(required = false) String data) {
        return seedService.seed(UseCase.parseOrDefault(useCase), dataVersion.choose(data));
    }

    /** Loads (or reloads) every UC05 or UC08 interaction into HAPI, in story order. The Subscriptions are stored switched off. */
    @PostMapping("/admin/seed-interactions/{useCase:uc05|uc08}")
    public InteractionsSeedService.SeedResult seedInteractions(@PathVariable String useCase, @RequestParam(required = false) String data) {
        return interactions.seed(useCase, dataVersion.choose(data));
    }

    /** What has been seeded, without the resource bodies. */
    @GetMapping("/package")
    public Map<String, Object> packageSummary(@RequestParam(required = false) String useCase) {
        Map<String, Object> m = new LinkedHashMap<>();
        PackageIndex idx = store.load(UseCase.parseOrDefault(useCase)).orElse(null);
        m.put("seeded", idx != null);
        if (idx != null) {
            m.put("ref", idx.ref());
            m.put("manifestId", idx.manifestId());
            m.put("resources", idx.resources().size());
            m.put("payloads", idx.payloads());
        }
        return m;
    }

    /** The package as read back from HAPI, as a transaction Bundle (what the sender starts from). */
    @GetMapping("/package/bundle")
    public ObjectNode packageBundle(@RequestParam(required = false) String useCase) {
        return reader.readBundle(UseCase.parseOrDefault(useCase));
    }
}

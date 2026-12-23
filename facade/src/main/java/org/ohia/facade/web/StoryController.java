package org.ohia.facade.web;

import java.util.LinkedHashMap;
import java.util.Map;
import org.ohia.facade.seed.DataVersion;
import org.ohia.facade.story.StorySeedService;
import org.ohia.facade.story.StoryStore;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The replayed UC03 story for the page's physician and family views: published test data, not a live exchange.
 * Read-only apart from the organizer's load. Under /ode, so it needs the shared token (Caddy, and OdeTokenFilter again).
 */
@RestController
public class StoryController {

    private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");
    private final StoryStore store;
    private final StorySeedService seed;
    private final DataVersion dataVersion;

    public StoryController(StoryStore store, StorySeedService seed, DataVersion dataVersion) {
        this.store = store;
        this.seed = seed;
        this.dataVersion = dataVersion;
    }

    @PostMapping("/ode/admin/seed-story/uc03")
    public StorySeedService.SeedResult load(@RequestParam(required = false) String data) {
        return seed.seedUc03(dataVersion.choose(data));
    }

    /** Whether the story is loaded, from which data commit, and how many entries each step has. */
    @GetMapping("/ode/story/uc03")
    public ResponseEntity<Map<String, Object>> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        var index = store.index(StorySeedService.UC03);
        out.put("useCase", StorySeedService.UC03);
        out.put("loaded", index.isPresent());
        index.ifPresent(i -> {
            out.put("ref", i.ref());
            out.put("loadedAt", i.loadedAt());
            out.put("entries", i.entries());
        });
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(out);
    }

    /** The cumulative Bundle as of one step of the story (1 = the referral, up to the last step). */
    @GetMapping("/ode/story/uc03/steps/{number}")
    public ResponseEntity<byte[]> step(@PathVariable int number) {
        return store.step(StorySeedService.UC03, number)
                .map(b -> ResponseEntity.ok().contentType(FHIR_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").header("X-Content-Type-Options", "nosniff").body(b))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}

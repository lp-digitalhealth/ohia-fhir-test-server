package org.ohia.facade.web;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.ehr.EhrPushService;
import org.ohia.facade.ehr.EhrRecords;
import org.ohia.facade.ehr.EhrSeedService;
import org.ohia.facade.seed.DataVersion;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The medical practice's seat (UC08): a practice with its own records and no FHIR. Shared token, like all of /ode/**. */
@RestController
public class EhrController {

    private final EhrSeedService seed;
    private final DataVersion dataVersion;
    private final EhrRecords records;
    private final EhrPushService push;

    public EhrController(EhrSeedService seed, DataVersion dataVersion, EhrRecords records, EhrPushService push) {
        this.records = records;
        this.push = push;
        this.seed = seed;
        this.dataVersion = dataVersion;
    }

    /** Loads the practice's records from the pinned commit, or the newest with data=latest. A second call changes nothing. */
    @PostMapping("/ode/admin/seed-ehr")
    public EhrSeedService.SeedResult seedEhr(@RequestParam(defaultValue = "uc08") String useCase, @RequestParam(required = false) String data) {
        if (!"uc08".equals(useCase)) {
            throw new BadDataException("Only useCase=uc08 has practice records.");
        }
        return seed.seedUc08(dataVersion.choose(data));
    }

    /** The practice's referral worklist. */
    @GetMapping("/ode/ehr/referrals")
    public JsonNode referrals() {
        return records.worklist();
    }

    /** One referral with everything its message is built from, by table. */
    @GetMapping("/ode/ehr/referrals/{id}")
    public ResponseEntity<JsonNode> referral(@PathVariable String id) {
        return ResponseEntity.of(records.referral(id).map(r -> (JsonNode) r));
    }

    /** The 360X message as it would be sent now. Nothing is sent or recorded. */
    @PostMapping("/ode/ehr/referrals/{id}/preview")
    public Map<String, Object> preview(@PathVariable String id) {
        return push.preview(id);
    }

    /** Builds the 360X package and sends it to the bridge: this server's own, or the registered one that the body names. */
    @PostMapping("/ode/ehr/referrals/{id}/push")
    public JsonNode push(@PathVariable String id, @RequestBody(required = false) EhrPushService.PushRequest request) {
        return push.push(id, request);
    }

    /** What was sent for a referral and what came back, the newest first. */
    @GetMapping("/ode/ehr/referrals/{id}/messages")
    public JsonNode messages(@PathVariable String id) {
        return push.messages(id);
    }

    /** The bridge in this server's settings, and whether a push to it can work. */
    @GetMapping("/ode/ehr/bridge")
    public Map<String, Object> bridge() {
        return push.bridge();
    }
}

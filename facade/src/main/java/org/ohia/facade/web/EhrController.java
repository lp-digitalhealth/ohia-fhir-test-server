package org.ohia.facade.web;

import org.ohia.facade.common.BadDataException;
import org.ohia.facade.ehr.EhrSeedService;
import org.ohia.facade.seed.DataVersion;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The medical practice's seat (UC08): a practice with its own records and no FHIR. Shared token, like all of /ode/**. */
@RestController
public class EhrController {

    private final EhrSeedService seed;
    private final DataVersion dataVersion;

    public EhrController(EhrSeedService seed, DataVersion dataVersion) {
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
}

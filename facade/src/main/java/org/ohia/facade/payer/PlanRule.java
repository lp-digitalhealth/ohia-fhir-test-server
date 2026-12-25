package org.ohia.facade.payer;

import java.util.List;
import java.util.Set;

/**
 * One plan this server stands in for, and its one fixed prior-authorization rule. Synthetic policy written for the
 * connectathon; not a real plan's rule.
 *
 * @param id               short name used in URLs and records ("dentaquest", "ctdhp")
 * @param label            what the plan is called on screen and in a card's source
 * @param payerMatch       words that identify this plan in a coverage's payer or plan name (for the page)
 * @param serviceId        the CDS Hooks service id, as the data repository's discovery file names it
 * @param codes            CDT codes that need prior authorization under this rule
 * @param documents        what the card says must come with the request
 * @param sampleRequestId  the request id of this server's own sample request for this plan
 * @param sampleNumber     the authorization number the published data gives that sample
 * @param numberPrefix     prefix of the authorization numbers given to other requests
 * @param validDays        how long an authorization is valid
 * @param hops             who handles a request, in order; more than one when intake and decision are different parties
 */
public record PlanRule(String id, String label, List<String> payerMatch, String serviceId, Set<String> codes, String documents, String sampleRequestId,
        String sampleNumber, String numberPrefix, int validDays, List<String> hops) {

    public static final PlanRule DENTAQUEST = new PlanRule("dentaquest", "DentaQuest", List.of("DentaQuest"), "dentaquest-d3320-d2950-d2740-pa-check",
            Set.of("D3320", "D2950", "D2740"), "clinical notes documenting medical necessity and the radiographs", "PA-REQ-2026-UC07-001", "TX-DQ-PA-2026-061204",
            "TX-DQ-PA-TEST-", 180, List.of("Received and decided by DentaQuest"));

    /**
     * Connecticut HUSKY dental (UC03). There is no dental plan company: the plan's administrator (BeneCare) takes the
     * request in and assigns it, and the state's fiscal agent (Gainwell) approves it (owner, 2026-12-01). They are
     * separate parties with separate addresses: see IntakeService. 91 days is the published sample's validity
     * (2026-09-02 to 2026-12-02).
     */
    public static final PlanRule CTDHP = new PlanRule("ctdhp", "CTDHP / HUSKY dental", List.of("Gainwell", "CTDHP", "HUSKY", "BeneCare"), "ctdhp-d4341-pa-check",
            Set.of("D4341"), "the periodontal risk assessment, the radiographs and the completed documentation questionnaire", "PA-REQ-2026-UC03-001", "CT-HUSKYB-PA-2026-00318",
            "CT-HUSKYB-PA-TEST-", 91, List.of("Assigned by BeneCare, the plan's administrator", "Approved by Gainwell, the state's fiscal agent"));

    public static final List<PlanRule> ALL = List.of(DENTAQUEST, CTDHP);

    public static PlanRule byService(String serviceId) {
        return ALL.stream().filter(r -> r.serviceId().equals(serviceId)).findFirst().orElse(null);
    }

    public static PlanRule byId(String id) {
        return ALL.stream().filter(r -> r.id().equals(id)).findFirst().orElse(null);
    }

    /** The plan whose rule covers any of these codes; DentaQuest when none does (as before there was a second plan). */
    public static PlanRule forCodes(List<String> requested) {
        return ALL.stream().filter(r -> requested.stream().anyMatch(r.codes()::contains)).findFirst().orElse(DENTAQUEST);
    }
}

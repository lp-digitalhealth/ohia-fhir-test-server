# Plan archive

Sections removed from [`PLAN.md`](PLAN.md) because they describe the November 2026 starting point, not the current design: the first architecture sketch, the original milestones, test results from the earlier Microsoft FHIR Server evaluation, and the first next-steps list. Kept for history; do not build from them. Current state is in [`CURRENT_STATE.md`](CURRENT_STATE.md).

## 7. Architecture (proposed; consistent with the FINAL decisions)

Facade language is OPEN (O1). Base-path names below are proposals.

```
Internet ── TLS proxy ── facade
                          ├─ /payer/fhir      DentaQuest (UC07)         ┐ one HAPI + PostgreSQL store,
                          ├─ /pms/fhir        Barton Springs PMS (UC04a)│ separate role base paths and
                          ├─ /platform/fhir   Meridian platform (UC04a) ┘ CapabilityStatements
                          ├─ /token, /authorize   backend auth + minimal SMART standalone launch
                          ├─ /cds-services    CRD (CDS Hooks)
                          ├─ /360x/direct     Direct/XDM receiver fed by the HISP (delivery OPEN, O2)
                          └─ → ode-360x-adapter (sidecar, reused as-is)
Store: HAPI FHIR JPA server (R4) + PostgreSQL
```

The test data reuses logical IDs across scenarios (for example the same patient in two use cases), so the seed must isolate or rewrite IDs. How is not yet decided.

### What each use case needs from the server

| Use case | Server role | Endpoints / behavior |
|---|---|---|
| **UC04a** teledentistry | Recipient of both platform and PMS | Receive the CDex provider-to-provider referral push (PMS); `Task`; `Appointment` / `AppointmentResponse`; receive the outcome summary (`ClinicalImpression` + `CarePlan`) back (platform); Subscription notices to the patient app. Per the UC04a companion guide (first half read): no CRD/DTR/PAS, no 360X, no HL7 v2, no Plan-Net. |
| **UC07** Texas Medicaid root canal | Payer (DentaQuest) | CRD `order-sign` service; DTR questionnaire package; PAS `Claim/$submit` returning a `ClaimResponse` with a PA number; receive the provider-to-payer `Communication`; ARex manifest pull and digest check; (360X does not apply to UC07, see S4); CMS-0057 Patient Access (PDex PA EOB) via SMART standalone launch. |

## 8. Milestones (re-cut; proposed, pending owner approval)

| M | Deliverable | Verified by |
|---|---|---|
| H | **HAPI spike.** Run HAPI + PostgreSQL; rerun the profile-loading and validation checks (US Core 6.1.0; Da Vinci IGs; non-conformant resource stored; narrative with a self-closed `<span/>`; two versions of one canonical); Subscription delivery; `private_key_jwt`; SUSHI build of the ODE FSH. | Pass/fail with request and response |
| M1 | Oracle VM (ARM), TLS, three role base paths, backend auth + minimal SMART standalone launch, loader keyed by canonical (F10), UC04a fixtures seeded | Public-URL `curl`; token flows |
| M2 | **UC04a end to end** | Scripted run against the live URL |
| M3 | **UC07 payer:** CRD, DTR, PAS, provider-to-payer `Communication` | Scripted run (needs the UC07 data, O13) |
| M4 | **CMS-0057 Patient Access:** PA EOB, patient-scoped read | A patient token sees only its own PA |
| M5 | UC07 ARex pull, imaging reference, 360X receiver (needs O2, O10, O14) | Per-feature tests |
| M6 | ODE referral validate-but-accept with feedback (F13; in scope), hardening, onboarding guide | Fresh-deploy test |


## 9. What has been tested (all in a temporary cloud sandbox)

### Microsoft FHIR Server (image `r4-fhir-server:5.2.36` + SQL Server 2025) — **history; nothing tested on HAPI yet**

- **VERIFIED, ran:** `/metadata` returned 200, FHIR 4.0.1, 146 resource types. With only `Security__Enabled=false` it returned 500 until a placeholder `Authority` was set (`SecurityProvider.cs` requires it).
- **VERIFIED:** US Core 6.1.0 loaded with 31 of 59 StructureDefinitions accepted as published. The other 28 were rejected by the server's narrative sanitizer (HTML5 parse). Cause: 26 contain a self-closed `<span/>`; 2 (`us-core-practitionerrole`, `us-core-relatedperson`) fail on `<img src>` ("Illegal attribute"). Why 31 other profiles with relative image paths pass is **UNEXPLAINED**.
- **VERIFIED:** with a labeled workaround (replace narrative on rejection) all of US Core 6.1.0 loaded and validated: a valid example Patient gave 0 errors (10 terminology warnings, since external ValueSets and licensed code systems are not loaded); the same Patient minus identifier, name and gender gave exactly 3 cardinality errors.
- **VERIFIED:** a non-conformant resource claiming a profile was stored unchanged, and `GET [type]/[id]/$validate?profile=…` reported its errors. `POST [type]/[id]/$validate` with a `Parameters` body returned HTTP 500 (`NullReferenceException`, cause not fully read).
- **VERIFIED:** HRex, CDex, ATR, PDex, PAS, CRD and DTR loaded beside US Core 6.1.0 only (0 request failures; 155 of 240 StructureDefinitions needed the narrative workaround). Validation through one Da Vinci profile (`hrex-patient-demographics`) worked; the other profiles and the 26 distinct `|7.0.0` US Core references were **not tested**. SDC 3.0.0, NDH and Subscriptions Backport profiles referenced by these IGs were not loaded.
- **VERIFIED:** loading by package `id` overwrote 13 profiles; conditional update by `url` + `version` fixed the pair tested.
- **VERIFIED:** storing two versions of one canonical URL worked, but profile resolution then failed for every form (unversioned and `|version`).
- **VERIFIED in source:** the server supports only SQL Server (and a Cosmos DB store being retired).
- **UNTESTED:** Subscription delivery, `private_key_jwt`, `Group/$export`, the SUSHI build of the ODE FSH, and any 360X receive.

### Hosting facts (secondary sources unless noted)

- Oracle Always Free: two x86 micro VMs (reported 1/8 OCPU, 1 GB each); the ARM (Ampere A1) allowance was **reportedly** cut in 2026 from 4 OCPU / 24 GB to 2 OCPU / 12 GB (sources conflict).
- HAPI's published build recipe targets `linux/amd64` and `linux/arm64/v8` (**VERIFIED** in the starter's `build-images.yaml`; the live image manifest was not checked because Docker Hub rate-limited the check).
- HAPI on PostgreSQL uses `org.postgresql.Driver`, the `HapiFhirPostgresDialect` and `hibernate.search.enabled: false` (from the starter's README; not run).
- HAPI IG install at runtime: `hapi.fhir.ig_runtime_upload_enabled` then `POST [server]/ImplementationGuide/$install`; REST-hook subscriptions: `hapi.fhir.subscription.resthook_enabled` (README; not run).
- Docker Hub rate-limited anonymous image pulls from the sandbox (HTTP 429); this may affect pulling HAPI and PostgreSQL images from some hosts.

## 12. Next steps (in order)

1. **Fix push access** (O11) so this plan and later work can reach `November_Testing`.
2. **HAPI spike** (milestone H), reporting each check as pass or fail with the actual request and response.
3. **Present the facade-language options** (O1) and the narrative/IG-revision findings from HAPI.
4. **Owner takes the Kno2 questions** (O2) and answers O13, O14 and O15.
5. Re-cut the milestone table into a final one and update this file.

## 13. Earlier artifacts

The first discovery document (`ohia-fhir-test-server/docs/00-discovery.md`) is on branch `claude/dazzling-faraday-emy148` of `lp-digitalhealth/federal-policy-health-scan`. It predates many decisions above (Microsoft server, Azure, the wide scope). Where it disagrees with this file, this file wins. It should be moved here or archived once push access works.

# Loading the two patient charts into the HAPI server (`/fhir`)

The charts of Joe Castle and Sarah Okonkwo are two FHIR transaction Bundles in the data repository (`g10-patient-api`). Each Bundle is a set of `PUT` entries with fixed ids, so loading is a single `POST` of the Bundle to the HAPI base, and loading it again changes nothing. This is separate from `/patient-data/fhir`, which the facade serves from its own stored copy; load HAPI only if you also want the charts in the general `/fhir` server.

**Tested:** both Bundles, as of the earlier commit `c3ecef1`, were posted to an empty HAPI FHIR server (latest image, R4, no validation) and created 67 and 51 resources. Sarah's chart has since gained the record of her dental exam, so it now creates 52. That newer Bundle was not posted to a HAPI server; the build loads it into the facade's own copy. Not tested against the VM's own HAPI (its image and settings may differ).

## Before you start

You need the server address and the shared token from your organizer. Put them in two shell variables (the address without `/fhir` at the end):

```bash
export OHIA_BASE="https://your-server-address"
```

```bash
export OHIA_TOKEN="the-shared-token"
```

## 1. Download the two Bundles (pinned commit)

```bash
curl -fsSL -o joe-castle-bundle.json https://raw.githubusercontent.com/lp-digitalhealth/ohia-test-data/16cd4d6d971e564bb9a0f2b1888a433f0becbcfb/2026-CMS-Connectathon/fhir-resources/purpose-built/g10-patient-api/joe-castle/joe-castle-bundle.json
```

```bash
curl -fsSL -o sarah-okonkwo-bundle.json https://raw.githubusercontent.com/lp-digitalhealth/ohia-test-data/16cd4d6d971e564bb9a0f2b1888a433f0becbcfb/2026-CMS-Connectathon/fhir-resources/purpose-built/g10-patient-api/sarah-okonkwo/sarah-okonkwo-bundle.json
```

## 2. Post each Bundle to HAPI

```bash
curl -sS -X POST -H "Authorization: Bearer $OHIA_TOKEN" -H "Content-Type: application/fhir+json" --data-binary @joe-castle-bundle.json "$OHIA_BASE/fhir" | head -c 300
```

```bash
curl -sS -X POST -H "Authorization: Bearer $OHIA_TOKEN" -H "Content-Type: application/fhir+json" --data-binary @sarah-okonkwo-bundle.json "$OHIA_BASE/fhir" | head -c 300
```

Each answer should begin `{"resourceType":"Bundle","type":"transaction-response"` (a first load reports 201 for every entry; a repeat load reports 200). An `OperationOutcome` instead means nothing was stored: read its `diagnostics` line.

## 3. Check it

```bash
curl -sS -H "Authorization: Bearer $OHIA_TOKEN" "$OHIA_BASE/fhir/Observation?patient=joe-patient-joe-castle&category=vital-signs&_summary=count"
```

`total` should be 9. For Sarah, `AllergyIntolerance?patient=sarah-patient-sarah-okonkwo` should hold one penicillin allergy.

## Things to know

- Ids carry a patient prefix (`joe-…`, `sarah-…`), so nothing collides with the UC07 and UC04a referral data already in HAPI, and the charts can be reloaded safely.
- HAPI is shared and this guide has no delete step. If a chart must be removed, ask the organizer.
- A Bundle that HAPI rejects stores nothing (a transaction is all or nothing). The first Sarah Bundle was rejected for that reason (a link HAPI does not allow); the pinned commit above has the repair.
- If the server's HAPI checks profiles on write, the ODE referral profile on each chart's `ServiceRequest` may be reported as unknown. The test HAPI here does not check.

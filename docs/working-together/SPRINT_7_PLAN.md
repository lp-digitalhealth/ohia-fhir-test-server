# Sprint 7 plan: sign-in for patients and for systems

**Status:** plan, written 2027-01-02 at the owner's request. No slice has started. The DICOM sprint that had this number is now [sprint 8](SPRINT_8_PLAN.md), and ICD-10 codes are [sprint 9](SPRINT_9_PLAN.md).

**Goal:** every app and every partner system signs in as itself and sees only what it may see. A patient's app opens one patient's records. A partner that this server has never met registers by itself, with a certificate, as ARex 0.3.0 asks.

**Today** one shared token opens almost everything. Only ARex has its own sign-in, and its partners are entered by hand.

## Two routes to the same server

One server, one set of data, one set of access rules. Two ways in, each with its own discovery, registration and token address. A client chooses its route by the discovery address that it reads.

```mermaid
flowchart LR
    A["Patient's app"] --> S
    A --> U
    B["Partner's system"] --> U
    B --> S
    S["Route 1: SMART<br/>/.well-known/smart-configuration<br/>registered by the organizer"] --> R
    U["Route 2: UDAP (FAST Security)<br/>/.well-known/udap<br/>registers itself with a certificate"] --> R
    R["One set of access rules:<br/>who, which patient, which records"] --> D["The same FHIR data"]
```

| | Route 1: SMART | Route 2: UDAP |
|---|---|---|
| How a client becomes known | The organizer registers it | It registers itself, with a certificate from a trust community |
| A patient's app | SMART App Launch 2.2.0 | The same login and consent page, with UDAP client authentication |
| A system without a user | SMART Backend Services | UDAP B2B, with the organization and the purpose of use in the request |
| In ARex 0.3.0 | Required, as the fallback | Required, and tried first |
| Needed for (g)(10) | Yes | No |

**Why separate addresses.** HL7's UDAP guide lets a server use one token address for both or two. Two keep the rules of one route from weakening the other. ARex also forbids a silent change from UDAP to SMART when a check fails (arex-64).

## What each address gets

| Address | Who calls it | New rule |
|---|---|---|
| `/patient-access/fhir` (CARIN Blue Button 2.2.0) | Patient's app | Token for one patient |
| `/patient-data/fhir` (US Core 6.1.0) | Patient's app; a system for bulk export | Token for one patient; for a system, a token for one group |
| `/provider-access/fhir` | Practice | The practice comes from its registration. Today it only writes its NPI in a header |
| `/payer/*`, `/cds-services/*`, `/hie/*`, `/ode/*` | Partner systems | System token, with scopes for that address |
| `/ode/admin/*` and the other organizer addresses | Organizer only | No partner token opens them. Today the shared token does |
| `/fhir` (HAPI) | Partner systems | System token; the scopes are checked before HAPI gets the request |
| `/360x/inbound` (bridge) | A practice's system | System token beside the bridge's own. Each message is recorded with its sender |
| `/arex` | Partner systems | Both routes, as ARex 0.3.0 requires |

## Slices

Each slice has its own issue, branch and draft pull request. A second agent reviews each one.

### Slice 1. The sign-in service, and systems on route 1

| # | Work | Done when |
|---|---|---|
| 1.1 | The sign-in service inside the facade, built on a maintained library, not on OAuth code of our own. First a short trial: does Spring Authorization Server fit beside what is there? If not, show the owner the alternatives | The trial is written down with its result |
| 1.2 | SMART Backend Services for the system addresses above, with scopes | A token for one address or record type does not open another. Each refusal has a test |
| 1.3 | The shared token keeps working beside it. One setting for each address turns it off | No team is locked out by the update |
| 1.4 | Provider Access takes the practice from the registration | A practice that writes another's NPI gets nothing of the other's |

### Slice 2. Patients' apps

| # | Work | Done when |
|---|---|---|
| 2.1 | Login page for the test patients, and a consent screen that says in plain words what the app gets | The person can say no, and can allow a part |
| 2.2 | Launch by the app itself, and launch from an EHR. (g)(10) tests both | A token for Joe does not open Sarah's records, at either address |
| 2.3 | The person's identity (OpenID Connect), longer access (refresh tokens), taking consent back, and a check of a token (introspection) | After consent is taken back, the app gets nothing |
| 2.4 | Linda signs in and sees Joe, her son | Her app gets Joe's records as his guardian, and no one else's |

### Slice 2b. What the patient sees, on both sides

Asked for by the owner on 2027-01-02. Read here as: the app that a patient uses (the tester, on a workstation), and what this server shows the patient. The patients are Angela Brooks (UC08), Joe Castle with his mother Linda (UC07), and Sarah Okonkwo (UC04a).

| # | Side | Work | Done when |
|---|---|---|---|
| 2b.1 | Tester | A patient's app in the browser, beside the medical record screen. It signs in at the server and keeps its tokens out of the page | Joe's claims and his chart open after login and consent, and nothing without |
| 2b.2 | Tester | The referral as the patient sees it: who asked, who will see them, by when, accepted or not, in plain words | Angela's app changes to "accepted" after the dentist has accepted |
| 2b.3 | Server | The patient's own page: log in, which apps have access, take it back | After it is taken back, the app of 2b.1 gets nothing |
| 2b.4 | Server | The referral at an address for patients, with the same access rules. Today it is only on `/fhir`, which no patient's app may open | Angela's app gets her referral, and no one else's |
| 2b.5 | Both | Only what helps a patient: no codes, no system names, readable on a phone and with a screen reader | The page check opens every screen at the width of a phone |

Needs 2.1 to 2.3. The "Family's app" workspace on this server's page shows a part of this today, without a login. It stays until the new app shows the same.

### Slice 3. Bulk export

| # | Work | Done when |
|---|---|---|
| 3.1 | Export of a group of patients from `/patient-data/fhir`, by HL7's Bulk Data guide 2.0.0 | A system starts an export, asks for its state, and fetches the files. Another system can not |
| 3.2 | The plan's export for a practice (`$davinci-data-export`), which UC07 left for later | The practice gets the members on its own list only |

### Slice 4. Route 2: UDAP

HL7's Security for Scalable Registration, Authentication, and Authorization, 2.0.0.

| # | Work | Done when |
|---|---|---|
| 4.1 | Signed discovery at `/.well-known/udap`, for each address | A client can check that the answer comes from this server |
| 4.2 | Registration by the client itself | A certificate from an accepted trust community is enough. One that is unknown, expired or withdrawn is refused |
| 4.3 | System sign-in (B2B) with organization and purpose of use | An organization that does not fit the certificate is refused |
| 4.4 | Patients' apps on this route: the login and consent of slice 2 | The same app works on both routes |
| 4.5 | A test certificate authority for OHIA, made on the server | No key is in a repository. A team gets its certificate in one step |

Login through another organization ("Tiered OAuth") is optional in the guide, and is not in this sprint.

### Slice 5. ARex 0.3.0

| # | Work | Done when |
|---|---|---|
| 5.1 | This server hands out images by both routes | Each new requirement (arex-19, 20, 62 to 70) has a test, or a line that says why not |
| 5.2 | This server and the bridge fetch images: UDAP first, SMART only where the guide allows it | A forged discovery answer stops the exchange. It does not change to SMART |
| 5.3 | The bridge hands out images by both routes | As 5.1, in Python |
| 5.4 | The audit record names the client, its organization and the route (arex-70, issue 142) | The organizer sees who fetched what |
| 5.5 | The published image lists are checked against 0.3.0 | The validator shows no new error. If test data must change, it merges first |

Partners on 0.2.0 sign in with SMART Backend Services. 0.3.0 keeps that as the fallback, so they are expected to keep working.

### Slice 6. The tester plays both sides

| # | Work | Done when |
|---|---|---|
| 6.1 | New cases: a patient's app, a system on route 1, a system on route 2, bulk export | Each case fails against a server with that rule broken |
| 6.2 | `arex-callback` with UDAP, also against the live server | It passes there, run by the owner |
| 6.3 | The medical record screen can sign in on either route | Angela Brooks's referral arrives by both |

### Slice 7. Proof from outside, and the live server

| # | Work | Done when |
|---|---|---|
| 7.1 | ONC's Inferno test kit for (g)(10) | Every failure is fixed, or listed with its reason |
| 7.2 | Inferno's UDAP kit, and its kit for SMART and UDAP together | The same |
| 7.3 | A guide for teams: which route, how to register, first request | Someone who did not build it connects with the guide alone |
| 7.4 | Update the live server, first on a copy | The old receipts are there, and the shared token still works until the owner turns it off |

**Order.** 1 comes first. 2 and 3 need 1, and 2b needs 2. 4 needs 1, and 4.4 needs 2. 5 needs 4. 6 grows with each slice. 7 is last, but Inferno runs from slice 2 on.

**First pull request:** slice 1.1 and discovery only. It changes nobody's access.

## To decide

| # | Question | Proposal |
|---|---|---|
| 1 | Whose certificates does this server accept? | OHIA's own test authority first. Others, such as the one of a Connectathon, can be added by a setting |
| 2 | ARex leaves the purposes of use to guides such as ours (arex-67). Which ones? | Treatment between clinicians, payment to a plan. To be confirmed before slice 4.3 |
| 3 | When does the shared token end? | Address by address, after the teams have moved. Not in this sprint's update |
| 4 | How does a test patient log in? | With a test password that the organizer gives out. The records are invented, but the page is public |
| 5 | Is "the patient on both sides" the patient's app **and** what the server shows the patient, as in slice 2b? Or the patient at the medical **and** at the dental practice? | The first. The second can be added: Angela's app would then open both practices |

## Risks

- This sprint is larger than sprint 6. Slices 1, 2, 2b, 4 and 5 are the core. Slice 3 can move without harm to ARex, but (g)(10) is not complete without it.
- A mistake here opens records or locks teams out. So each rule gets a test that must fail, and a security review of its own comes before the live update.
- Inferno's UDAP kit tests version 1.0 of the guide. What is new in 2.0.0 is covered only by our own tests.
- ARex is a draft and can change again.
- Passing Inferno is a test result, not a certification. The server will not be called certified.

## Sources

| What | Where | Read |
|---|---|---|
| ARex 0.3.0, draft of 2026-12-28 | [Change log](https://fhir.onyxhealth.io/us/arex/0.3.0/en/changes.html), [Security](https://fhir.onyxhealth.io/us/arex/0.3.0/en/security.html) | 2027-01-02 |
| UDAP Security 2.0.0 | [hl7.org/fhir/us/udap-security](https://hl7.org/fhir/us/udap-security/) | 2027-01-02 |
| (g)(10) test kit | [Inferno](https://github.com/onc-healthit/onc-certification-g10-test-kit) | 2027-01-02. It accepts US Core 6.1.0, SMART 2.2.0 and Bulk Data 2.0.0 |
| UDAP test kits | [UDAP Security](https://github.com/inferno-framework/udap-security-test-kit), [SMART and UDAP together](https://github.com/inferno-framework/smart-udap-harmonization-test-kit) | 2027-01-02 |

**(g)(10) itself is not changing** (owner, 2027-01-02).

**Not checked yet:** the details of (g)(10)'s test procedure, and what CARIN Blue Button 2.2.0 asks of the sign-in. Both are read before slice 2.

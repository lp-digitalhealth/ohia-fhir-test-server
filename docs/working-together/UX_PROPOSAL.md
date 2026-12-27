# UX Proposal — one page for developers and for business users

**Status:** design record, written 2026-11-29 as a proposal. Most of sections 4 to 6 were built in Sprints 1 and 2 (see [`CURRENT_STATE.md`](CURRENT_STATE.md) and [`BUILD_LOG.md`](BUILD_LOG.md)); the "Server today" column in section 2 describes the server **at the time of writing**, not now. Decisions follow the labels in [`PLAN.md`](PLAN.md).

**Purpose:** today's page (`facade/src/main/resources/static/viewer/`) shows what was received and sent, for testers. This proposal makes the same page useful to developers and shows dentists, office staff, payers and patients why the exchange matters.

**Sources read:** the use cases, companion guides and stakeholder matrix in `ohia-test-data` (`2026-CMS-Connectathon/` and `2026-usrealm-testdata/use-cases/README.md`), and this repo's `CURRENT_STATE` document.

## 1. What the use cases enable

Every scenario has the same five beats. The page should show them.

| Beat | What happens | Examples from the narratives |
|---|---|---|
| Check coverage | Benefit check or prior authorization before care | UC02a (approved in 4 days); UC02b (no PA, same-morning referral); UC07 (three procedures, one authorization) |
| Refer | Structured referral with images, no fax | UC04a (received "within a minute"); UC07 (radiographs open in the dentist's own viewer by 10:30) |
| Schedule | Receiving office accepts and books | UC04a (confirmed by 8:47 PM for 10 AM next day) |
| Close the loop | Summary returns to the referrer | UC02a (summary by 11:30 the same day); UC01 (clearance unlocks the radiation PA) |
| Bill and show the patient | Claims, then the patient sees the EOB | UC07 I6 (Linda sees two EOBs, owes $0); US Realm patients (owe $72, $114, $835) |

## 2. Actors

| Actor | Named in the data | What they need | Server today |
|---|---|---|---|
| Integration developer / tester | Connectathon participants | Did my exchange work, and why not | Built: send, receive, receipts, ARex pull, image viewer |
| Referring clinician | Dr. Parker, Dr. Webb, Dr. Whitfield, Dr. Smith | Where is my patient's referral; what came back | Sent list only; no status changes |
| Receiving dentist: referral request | Dr. Garcia, Dr. Nair, Dr. Maxil, Dr. Watson | Inbox item: who referred, patient, tooth, reason, urgency, coverage; accept and book | Receive and list for UC04a and UC07; no accept/book |
| Receiving dentist: clinical data in the PMS | Same | The passed data filed in the chart: conditions, findings by tooth, medications, allergies, flags, images, each marked with its source practice | Stored in HAPI; the page shows only findings and images |
| Front desk | Schedulers at each receiving practice | The inbox, an eligibility check, the appointment confirmation back to the referrer | Not built |
| Back office: PA coordinator | "Dr. Parker's staff", Dr. Garcia's staff | CRD result, the DTR questionnaire with pre-filled answers, the medical-necessity documentation (notes and images as an ARex manifest), clinical data from the payer's Provider Access API | Not built; UC07 I2 fixtures exist |
| Back office: biller | Billing offices | Claim lines with the PA number carried through, then the EOB | Oral EOB read is built |
| Payer: referral notification | DentaQuest (UC07 I1) | A feed of "referral in motion" notices, later linked to the PA request and the claims | Not built; fixture exists |
| Payer: PAS review | DentaQuest, Gainwell, IBX | The request with its service lines, questionnaire answers, clinical data and attached images in a viewer with digest checks; a decision per line | Not built; the image viewer is reusable |
| Patient or guardian | See section 5 | Plain-language status and what they owe | UC07 I6 coverage and EOBs |
| Business observer | OHIA members, CMS, practice owners | The before/after story without reading JSON | Nothing |
| HIE | Connie (UC03) | Shown as a routing strip on each exchange, not a screen of its own | Not built; see section 6 |

**Provider Access API is new scope.** The stakeholder matrix marks it not required in every designed interaction. **OPEN:** which interactions use it (proposed: UC07 I2 and UC03 I3, the PA steps).

## 3. Reference screenshots

Each of these loaded and was looked at on 2026-11-29.

**Owner's rule (2026-11-29): same data, different look.** These references show which fields and statuses each actor already works with. The page shows the same data in its own layout, styling, wording and icons; it does not reproduce any product's screen. The aim is to show what is possible, not to imitate a product.

- The references are linked, never copied into this repository or shown on the page.
- No vendor names, logos, trade dress or product-specific terms appear in the UI.
- The page uses one visual design of its own across all roles, so no role view resembles a particular practice-management, EHR or payer product.
- CDT codes appear only as the test data carries them, under the existing ADA permission for OHIA testing (plan, O8).

| Actor | Reference | Data it shows that we also need |
|---|---|---|
| Developer | [Inferno test suite](https://inferno-framework.github.io/assets/images/test-suite-landing.png) ([docs](https://inferno-framework.github.io/docs/user-interface)) | Scenarios and steps, a result per step, a way to run them all |
| Developer | [Square webhook logs](https://developer.squareup.com/docs/_assets/images/webhook-logs-features.4589f963.png) ([docs](https://developer.squareup.com/docs/devtools/webhook-logs)) | Per exchange: status code, type, address, time; filtering |
| Referring clinician | [Open Dental "Referrals for Patient"](https://opendental.com/manual/images/referralsForPatient.png) ([manual](https://opendental.com/manual/referrals.html)) | Per referral: to/from, date, status, tooth and procedure, note |
| Receiving practice | [Dentrix Ascend Tx Planner](https://learn.dentrixascend.com/wp-content/uploads/word-image-39912-7.png) ([guide](https://learn.dentrixascend.com/outbound-referrals/)) | Referral states with counts; procedure code and tooth per item |
| Back office and payer | [WA ProviderOne PA status guide](https://www.hca.wa.gov/assets/billers-and-providers/providerone-check-authorization-status.pdf), slides 4–5 | Authorization number, dates and requester; service lines with tooth, units and status; the set of statuses |
| Patient | [MyChart referrals list](https://www.austinregionalclinic.com/templates/ARCRD/Assets/view-your-referrals-2.jpg) ([guide](https://www.austinregionalclinic.com/patient-guide/mychart-tips/view-your-referrals)) | Per referral: who to, who from, date, authorization status |
| Patient and biller | [ADA model EOB](https://www.ada.org/-/media/project/ada-organization/ada/ada-org/files/resources/practice/dental-insurance/model-eob-statement.pdf) | The fields dentists expect on an EOB: procedure code, tooth, fee, allowance, paid, patient responsibility |

**Not found:** a real screenshot of a CRD card or DTR questionnaire inside an EHR, or of a dental payer's member app. CareStack and Intiveo referral-portal pages refused the fetch; the DentaQuest provider guide link is dead.

## 4. Proposed screens

**Overall shape:** one page with two linked modes, replacing today's three tabs.

- **Story mode** shows a use case as a timeline of the five beats, with a role switcher across the top.
- **Workbench mode** is the developer view of the same exchanges, and keeps today's Send, Received and Sent functions.
- Every story step links to its exchange in the Workbench ("Show the exchange"), and every exchange links back ("What this means").

| Actor | Screen | Live data today? |
|---|---|---|
| Developer | Scenario rail (use case → interaction) with pass/fail per step; exchange log table; detail pane with request, response, ARex pull trace and image checksums | Yes |
| Receiving dentist: referral | Inbox in buckets (New, Scheduled, Completed); opening one shows patient, tooth, reason, coverage; "Accept and book" | Inbox yes; actions no |
| Receiving dentist: chart | Patient chart view of the passed clinical data, each item marked with its source practice, linked from the inbox item; the existing image viewer | Data stored; view not built |
| Front desk | The inbox plus eligibility result and appointment confirmation | No |
| Referring clinician | Outbound list; status and timeline per referral; the returned summary | Sent list yes; status no |
| PA coordinator | CRD result; DTR questionnaire with pre-filled answers; attached documentation; Provider Access data; PA status and number | No (fixtures only) |
| Biller | Claim lines with the PA number; the EOB with the standard dental EOB fields | EOB yes |
| Payer: notifications | Feed of referral notices, each linked to its later PA request and claims | No |
| Payer: PAS review | Request header, service lines, questionnaire answers, clinical data, image viewer with digest check, decision per line; "what the member sees" preview | No |
| Patient / guardian | Phone-width view: referral card with status pill, notification feed, EOB cards (billed, plan paid, you owe); guardian banner | UC07 I6 only |
| Business observer | Story mode with a "before" column beside each beat, using the narratives' own figures | Static text |

**Two rules from the narratives:**

- **Silent steps stay silent.** UC01 says a patient app that notifies on the provider-to-provider dose query "is doing the wrong thing". Billing and in-visit steps are also silent.
- **Label what is simulated.** A screen fed by fixtures and not by a real exchange says so.

## 5. Patient or guardian, by use case

| Use case | Who is looking | What they see | What stays silent | Server today |
|---|---|---|---|---|
| UC01 | John Smith, 63 | One view across cancer centre and dental records: referral sent, appointment scheduled, clearance sent, PA approved; the radiation start date moves | The dose query between dentist and physicist; the 14-day delay note | Nothing |
| UC02a | Frank Castle, 53 | PA approved, referral sent, appointment confirmed, referral complete | Eligibility re-check, the claim | EOB only |
| UC02b | Frank Castle | Referral sent the same morning (no PA wait), appointment confirmed, referral complete | Implant device record, the two-line claim | EOB only |
| UC03 | Timothy Jones's parents, for a 6-year-old | Referral created; three months later, "dental visit complete, care plan available" | Records arriving via Connie, the PA, both doctors' summaries, billing | EOB only |
| UC04a | Sarah Okonkwo, 34 | Coverage check and photo capture in the app, referral sent, appointment confirmed for 10 AM, summary and recovery guidance | The root canal visit, the two claims | Referral with photos, EOBs |
| UC04b | Darius Reyes, 28 | A dentist who takes Medicaid found before the visit, referral sent, appointment confirmed, care plan, then a follow-up message about diabetes | The two extra teeth found, the claims | Nothing (no fixtures) |
| UC05 | Maya Torres, 44 | "Oral appliance approved"; PA status and the EOB from the payer | Sleep study exchange, lab order | Nothing |
| UC06 | Robert Vasquez, 47 | Referral sent, home test result and diagnosis, PA approved, care plan | Copy to his PCP, the medical-plan billing | Nothing |
| UC07 | Linda Castle, for Joe, 16 | Her consent at the visit; two EOBs with the PA number, owes $0 | Payer notice, PA cycle, closing the loop | Coverage and EOBs (I6) |

**Changed by the owner on 2026-12-27: three messages** (referral sent; approved and booked; treatment complete). Not built: [sprint 6, slice 9](SPRINT_6_PLAN.md#slice-9-dicom-from-this-server). Before that: **DECIDED (owner, 2026-11-30): UC07 sends the guardian no notifications.** Linda Castle sees the outcome when she opens the plan's app (interaction 6). The four notifications in `UC-Pediatric-RootCanal-Restorative.md` are not built.

## 6. UC03 and the HIE (Connie)

UC03 is a medical-to-dental referral routed through Connecticut's HIE. It adds screens and server functions the dental-to-dental cases do not need.

| Actor | Screen | What is new compared with UC07 |
|---|---|---|
| Pediatrician (Dr. Smith) | Outbound referral with a "find a dentist" step, then the returned dental summary | Directory search; a medical clinician reading dental findings |
| HIE (Connie) | Routing strip on every exchange: sender → Connie → recipient, with who handled it and when | The chain-of-custody trail |
| Receiving dentist (Dr. Watson) | Inbox plus a "medical record arrived" panel a week before the visit: diabetes, pump, HbA1c, medications | Discrete medical data; the diabetes flag at the top |
| PA coordinator | Tracker spanning intake at BeneCare and decision at Gainwell | One more hop than UC07 I2 |
| Endocrinologist | A different summary from the pediatrician's, with a flag to review HbA1c | One visit, two recipients, two summaries |
| Guardians | Phone view with a proxy banner; two notifications only | Grandparents bring him; parents get the notices |
| Business observer | The "3-month wait" beat: gingivitis became periodontitis | The access gap is the story, not speed |

**Server functions UC03 adds:**

| Function | Needed for | Status |
|---|---|---|
| Receive a UC03 referral (medical-to-dental) | I1 | Built 2026-11-30 (through the HIE seat) |
| Accept a records `collection` Bundle with Provenance/AuditEvent for the HIE hop | I2 | Built 2026-11-30 (through the HIE seat) |
| Play the HIE: accept, record custody, forward to one or two recipients | I1, I2, I4 | I1, I2 and I4 built 2026-11-30 (I4 to two recipients) |
| Directory search (Plan-Net) | I1 | Not built |
| CRD card, DTR questionnaire, PAS decision | I3 | Built 2026-12-01 as a second stand-in plan; intake and decision are one address |
| Task status updates and guardian notifications | I1, I4 | Not built; HAPI refused the UC04a Subscription (O9) |
| Serve the UC03 EOB | I5 | Built |

**Owner's direction (2026-11-29):** the harness — this server and `ohia-facade-tester` together — must be able to play all three seats, so a participant can bring any one.

| Participant brings | Harness plays |
|---|---|
| The medical sender | Connie and the dental receiver |
| The HIE | The sender and the receiver |
| The dental receiver | The sender and Connie |

**Built 2026-11-30 for the referral (interaction 1): all three rows above work; see [`CURRENT_STATE.md`](CURRENT_STATE.md).** Earlier note, kept for the record: **OPEN (proposed split):** the tester plays the medical sender; this server plays Connie and the dental receiver. The server then plays two parties at once, so it needs a separate address and identity for each (the role base paths listed as not built).

## 7. Decisions

| # | Question | Proposed |
|---|---|---|
| 1 | Which use case leads the new page? | UC07 (most live coverage, guardian story), then UC04a, then UC03 |
| 2 | Simulated or real workflow steps for scheduling, loop closure and PA? | Replay fixtures first, clearly labelled |
| 3 | Are role views read-only, or do actions such as "Accept and book" change server state? | Read-only first |
| 4 | Order of server work | The CRD/DTR/PAS stub (serves UC07 I2 and UC03 I3), then UC03 receive and records, then Connie routing |
| 5 | Where the Provider Access API is used | UC07 I2 and UC03 I3 |
| 6 | UC07 guardian notifications: none, or the four in the Restorative narrative | **Changed 2026-12-27: three messages** (2026-11-30: none) |
| 7 | Seat split for the Connie case | As in section 6 |

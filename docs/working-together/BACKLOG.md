# Backlog

**Status:** a list, started 2026-12-26 as sprint 7. No item belongs to a sprint. [Sprint 6](SPRINT_6_PLAN.md) is done. Next are [7](SPRINT_7_PLAN.md), [8](SPRINT_8_PLAN.md) and [9](SPRINT_9_PLAN.md).

## Work moved out of earlier sprints

| # | Work | Why | Done when |
|---|---|---|---|
| 1 | Test the bridge with ONC's own 360X samples (bridge issue 13) | The bridge was tested only with messages that we built from the 360X documents | Each sample is a test, unchanged. A sample that the bridge reads wrongly is fixed or shown to the owner |
| 2 | **Done on 2026-12-29:** update the live server, first on a copy | One update after sprint 6, not one for each change (owner, 2026-12-26) | The old receipts are still there, and the practice's records are loaded |
| 3 | **Done on 2026-12-29:** a referral pushed to the live server's own bridge over public `https` | Never done on the live server before | The file appeared, and the owner saw "Received by the bridge" on the page |
| 4 | A bridge that OHIA hosts for the teams during a Connectathon or an OHIA test (owner, 2026-12-27) | The bridge beside the live server only takes referrals in. Since issue 210 a team can read the FHIR on the server, but it can not answer. A bridge has one token, and who has it can read every referral, so teams can not share one without seeing each other's | Each team sends, reads and answers its own referrals, and can not read another team's |
| 5 | ARex 0.3.0 (draft of 2026-12-28). This server follows 0.2.0 | Its sign-in is FAST Security (UDAP) first, and SMART Backend Services only as the fallback. The image lists look the same. **Decided on 2027-01-02: [sprint 7](SPRINT_7_PLAN.md)** | See slice 5 there |

**Where the samples are.** ONC, not HL7, publishes them, in the 360X implementation guide on its wiki: [Transaction Contents](https://oncprojectracking.healthit.gov/wiki/x/jwA0BQ). Each transaction's page has a sample message. Another page there names a sample package, `XDM_SAMPLE.ZIP`. The build sessions can not reach that site: the owner allows `oncprojectracking.healthit.gov`, or saves the files. They are not put in a repository before their terms of use are known.

**Until then,** the onboarding guide says that the bridge was not tested with them.

## Retire `ode-ig`

**Decided by the owner on 2026-12-27:** in the end the guide is [`HL7/ode`](https://github.com/HL7/ode), and `ode-ig` is retired. `HL7/ode` is only a skeleton today and will be rewritten. The full test data stays in `ohia-test-data`, and the guide links to it. No date is set. Nothing is pushed to `HL7/ode` before OHIA has internal consensus.

| # | Work | Done when |
|---|---|---|
| 1 | The rewritten guide links to `ohia-test-data` | A reader of the guide finds the test data |
| 2 | HL7's validator in the builds of `ohia-test-data` and of the bridge uses `HL7/ode` instead of `ode-ig` | Both builds pass |
| 3 | Correct the links in our repositories, and archive `ode-ig` | No document names it as the current guide |

## Clinical review

Outside the sprints: it starts when the owner's two experts have time. No sprint waits for it. While the experts read, the messages do not change.

| # | Work | Done when |
|---|---|---|
| 1 | The owner invites a nephrologist and a dentist and agrees a date | Two names and a date |
| 2 | Prepare one package for each: the letter as a person reads it, the lists, and the FHIR result side by side, with the questions below. No FHIR knowledge needed | The owner has read it first |
| 3 | Two or three de-identified referral notes from real systems, converted, and compared line by line with their notes | Each fact that is lost or wrong becomes a test and is fixed |
| 4 | Build in their corrections, and show them the result | Both say yes. Only then may the content be called clinically reviewed |

**Questions for the experts**

| For | Question | What we do today |
|---|---|---|
| Nephrologist | Would you send this letter? Is anything missing that a dentist needs before treating a dialysis patient? | The letter as it is |
| Nephrologist | Is "end-stage renal disease" with dialysis still the right wording, with SNOMED's replacement code beside it, *Chronic kidney disease stage 5*? | See the decision on [the inactive kidney code](SPRINT_5_PLAN.md#the-inactive-kidney-code) |
| Nephrologist | By which date should the dentist see Angela Brooks, and why? | February 16, two weeks after the referral, is our assumption |
| Dentist | Is the exam code right in each use case? UC05's exam is `D0150`; `D0160` names sleep-related breathing disorders and builds on an earlier comprehensive exam | `D0140` in UC02, UC04a and UC07; `D0150` in UC01, UC03, UC05 and UC08 |
| Dentist | Do you see at once what is asked of you, by when, and what is risky? | Reason, date and lists |
| Both | A code says that a drug is active, and the text beside it says "stopped". Is it safe to show it as active, with "Check with the sender"? | We do that |
| Dentist | UC04a's sample images: may the referral's photos show healthy-looking teeth? Is the radiograph after the root canal tooth #9, taken at the end of the visit, sent to the referring dentist, and without a line of its own on the claim? | The photos and the radiograph are from open research datasets. `ohia-test-data` pull requests 159 and 161 |
| Both | Is "no known drug allergies" shown clearly enough, apart from "no known allergies"? | See the decision on [the allergy code](SPRINT_5_PLAN.md#the-allergy-code-in-uc08) |

## Small items from sprints 5 and 6

Found on the way, and not fixed. Each is fixed when a sprint works on that part.

| # | Item | Where |
|---|---|---|
| 5a | A referral from the dental intake form names only the converter in its Provenance, not who wrote it | Bridge |
| 5b | For a referral that the dentist places: if a corrected one is stored on the FHIR server and sending it then fails, the first and the corrected one are both open there | Bridge |
| 5c | UC08's re-evaluation is called "clinical and radiographic", and no radiograph is listed for that day | Test data, for the dentist in the [clinical review](#clinical-review) |
| 5d | UC04a's virtual visit has only `D9995`. Payers usually ask for an exam code beside it | Test data, the owner decides |
| 5e | UC04b names `D0120`, a periodic exam. It has documents only, no data | Test data, with `ohia-test-data` issue 91 |
| 5f | UC01's healing check has no CDT code | Test data, for the dentist in the [clinical review](#clinical-review) |
| 5g | The bridge's intake for a dentist's referral has no field for the tooth. A referral to another dentist therefore does not claim the guide's profile, which requires it | Bridge |
| 6a | The bridge cuts the summary of a result at 1000 characters and does not say so. The whole note is attached | Bridge |

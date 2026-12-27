# Start here: sprint 5 after slice 4

**Used, kept as a record (2026-12-27).** Slices 5 and 6 are done since. What is left of sprint 5 is slice 8, UC07's documents: see [`SPRINT_5_PLAN.md`](SPRINT_5_PLAN.md).

**Written 2026-12-26.** For a new chat. Slices 1 to 4 are done. The next one is slice 5, the guide (`ode-ig`). The plan is [`SPRINT_5_PLAN.md`](SPRINT_5_PLAN.md). It holds every decision of the owner. This page holds what the plan does not.

**Look first:** the server's pull request for slice 4 ("US Core") must be merged. If it is, nothing of slice 4 is open. The only pull request on hold is `ohia-test-data` 120.

## The order from here

| Slice | What | Notes |
|---|---|---|
| **5** | The guide (`ode-ig`) | Every decision is made, but see "Still open" |
| 6 | The bridge's architecture document (with Mermaid diagrams) and its usage document, which is the onboarding guide | No trial by an outside team |
| 8 | UC07's documents | Take out "sensitivity to cold". Add the exam code: show it to the owner in the pull request first |

Sprint 6 follows. The clinical review is now its slice 7. The live server is updated after it.

## The owner's rules

**Work**

- Every change has an issue, a branch and a draft pull request that links the issue.
- The owner says yes to each merge. Test data merges before the server change that pins it, with a merge commit.
- Each fix has a test that fails without it. Someone other than the author reviews each slice.
- Report what was run and what was not. If a check fails, show the output.
- Decisions are asked in words: what it is about, the choices, what each leads to, and a recommendation. What is under "Already decided" in the plan is not reopened.

**Content**

- Never change a 360X message to make the bridge pass. If one looks wrong, show the owner.
- Never invent a code. Dentists do not code diagnoses: dental findings are text. SNOMED CT is optional beside the text. A medical diagnosis has a medical code. Dental claims are CDT only.
- The clinicians' original descriptions are kept in every use case. A code or its official name stands beside the words, never in their place.
- No CDT codes in the guide. In test data, no new CDT code without asking.
- A date tells how urgent a referral is, never a word. "Urgent" belongs to a prior authorization request.
- Extensions stay optional. No modifier extensions. Validator errors that come only from oral extensions are listed apart.
- Do not use the word "clearance" in new text. Never call the claims work an "IG". Do not start the translator.
- NPIs come from `2026-CMS-Connectathon/npi/` only. No server addresses, tokens, real patient data or contact details in a repository.
- "Not clinically reviewed" until both experts have said yes.
- `HL7/ode` is reference only. If `ode-ig` changes: 0 errors in SUSHI, and 0 errors and 0 broken links in the IG Publisher.
- Clinical content follows guidelines that were looked up. An assumed detail is listed for the owner to check.

**Writing**

- Markdown only, plain and short. Use cases and interactions read like a clinician's notes.
- One use case at a time, one pull request each. The documents and the FHIR data must match.

## Use cases: work that is not in a slice

| Use case | Open |
|---|---|
| UC01, UC02, UC04a, UC05 | The exam's CDT code is to be added (approved). Show each code in the pull request |
| UC01 | A second periapical film, `D0230` (approved). Assumed details and the radiation billing codes are not yet checked by the owner |
| UC02a | Section I holds Joe Castle's text. Frank's is to be restored (`ohia-test-data` issue 91) |
| UC03 | The dentist's review, `ohia-test-data` pull request 120, is **on hold**. Two medical questions are open: E10.9 beside E10.65 or E10.630, and K05.00 or K05.10 |
| UC05 | The place of service stays "office" |
| UC07 | 16 open validator errors about the member number (CARIN `memberid`) |
| UC08 | Who advises on Plavix, and why. Angela's February 16 date. UC08A's table still lists ICD codes for dental findings |

## Still open with the owner

- Two open points were answered on 2026-12-26: the guide says nothing about "urgent", and no outside team tries the bridge in sprint 6.
- The Google Doc of UC08 still has the old "urgent" text. The owner shares the new one and marks the old one.
- The issue about dental codes in Da Vinci's prior authorization profile: the owner submits it.

## Things that cost time to find out

- The server and the bridge's own build pin the same commit of `ohia-test-data`.
- The tester (`ohia-facade-tester`) holds copies of the referrals of UC03 and UC04a. Copy them again when the published ones change. It has no check for UC08 or the bridge, and none is planned.
- A new column in the practice's records needs: the test data's record files, a file `V<n>__….sql`, the message builder, and a line in `facade/e2e/ehr_full_record.sql` and `.py`.
- `IN1-17` says who the insured person is to the patient. Our column `coverage.relationship` says it the other way round, as FHIR does.
- Never run here: the Docker containers. Never tried: a real 360X partner.
- Bridge branches off `main` conflict in `CHANGELOG.md` only: each adds an entry at the top. Merge one branch into the next, and GitHub checks them all at the same time.
- The bridge's check `fhir-output` can fail because HL7's terminology server does not answer. Run it again.
- An independent review found serious faults in each round of slice 3, also in the fixes. Plan for a second look.
- The bridge's `main` wants an approving review. The owner's override was for the chat of 2026-12-26 only: ask again.
- The bridge's build pins test data in two places in `.github/workflows/ci.yml`. The server pins it in `application.yml` (12 lines), in `facade/e2e/run_uc04a_e2e.py`, in `CURRENT_STATE.md` and in `BUILD_LOG.md`, with copies in `facade/src/test/resources/uc08-kidney`.
- The server pins the bridge in `deploy/docker-compose.yml`. The live server is updated after sprint 6.
- `facade/e2e/ehr_e2e.sh` runs the whole chain (page, database, package, bridge, file) with a local PostgreSQL 16 in about a minute.
- HL7's validator on the bridge's files: `python/tools/validate_output.py` in the bridge. It needs the guide built with SUSHI first.

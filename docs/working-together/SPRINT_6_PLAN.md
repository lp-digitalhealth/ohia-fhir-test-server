# Sprint 6 plan: a team can own the bridge

**Status:** done on 2026-12-28; see [the checks](#sprint-done-when). First written 2026-12-24, rewritten 2026-12-27 at the owner's word: the scope was too big. It follows [sprint 5](SPRINT_5_PLAN.md).

**Goal:** a team outside OHIA installs the bridge, proves that it works, and looks after it without asking us.

**No new test data (owner, 2026-12-27).** Everything the tests need is in `ohia-test-data`. The tester that we have, `ohia-facade-tester`, is connected to it and gets one new case. No separate test kit is built.

| Slice | What it gives | Repositories | Size |
|---|---|---|---|
| [1. Install and own](#slice-1-install-and-own) | One download with a version number, and one page on who does what | `ode-360x-adapter` | S |
| [2. The tester](#slice-2-the-tester) | It loads the use cases, also into a team's own server, and shows whether a team's own bridge works | `ohia-facade-tester`, `ode-360x-adapter`, this one | L |

They can start together. Slice 2 ends after slice 1, because its case is run against the installed download.

## Slice 1. Install and own

| # | Today | Work | Done when |
|---|---|---|---|
| 1.1 | A team copies the source code. The code says version 0.1.0, but the repository has no release | Version 1.0: a Python package and a container image, with a list of changes | On a clean machine, with the download and the onboarding guide alone, the sample referral arrives as FHIR |
| 1.2 | The guide shows the way with the source code only | The guide shows the way with the download. A presentation in Markdown shows a team how to install it | The build follows the guide on Linux and on Windows, and the presentation shows the same commands. No trial by a person: that is what a Connectathon is for (owner, 2026-12-27) |
| 1.3 | The onboarding guide says [what is yours and what is OHIA's](https://github.com/lp-digitalhealth/ode-360x-adapter/blob/main/docs/ONBOARDING.md#what-is-yours-and-what-is-ohias), how to take a new version, and how to report a problem without patient data. It does not say who proves that the bridge works after a change, or how a team proposes a change | Add the first two rows of the table below | A team finds all four rows in the guide |

| Topic | The team that owns the bridge | OHIA |
|---|---|---|
| Changes for their own system | Yes, in their copy or as a proposal to us | Reviews proposals |
| Proof that it still works after a change | Runs the tester | Provides the tester |
| New versions of 360X, US Core and ODE | Takes the new version | Publishes it |
| Reporting a fault | Reports it, without patient data | Answers |

What OHIA promises: see [the decision](#what-ohia-promises).

## Slice 2. The tester

`ohia-facade-tester` already runs cases against a system at any address, explains each step, and hides the token in its report. Its six cases test this server. None tests the bridge.

| # | Today | Work | Done when |
|---|---|---|---|
| 2.1 | The tester holds its own copies of UC03's and UC04a's referral. They are copied again by hand | **Load the data from `ohia-test-data` (owner, 2026-12-27).** A command `load` fetches the use cases that a team names, or all of them, when the tester is installed. Run again, it reloads them. It says which use cases and which version it holds | On a clean machine: install, load, run. No copy of a published file is left in the tester. The cases still pass |
| 2.2 | | The tester names one version of `ohia-test-data` that its cases are checked with, and loads that one. A team can ask for another, for example the newest. After loading, the cases run without a network | A case whose use case is not loaded says so, and names the command |
| 2.3 | The data gets onto this server with its own script. Another team has no way but by hand | **Load the use cases into a team's own FHIR server too (owner, 2026-12-27).** A separate command, never part of `load` or of a test. It shows the address and the use cases, and asks before it writes. A team chooses up to which interaction. Run again, it puts the published records back. For test servers only | Into an empty HAPI server: every record is there, and a second run adds none. Without a yes, nothing is written. A record that the server refuses is named |
| 2.4 | No case for the bridge | A `bridge` case that uses the 360X messages of UC08. Only the referral number changes. See the table below | It passes against a bridge installed from slice 1. Each step fails when the bridge is broken on purpose at that point |
| 2.5 | The tester takes any address and token, but every case needs this server | The `bridge` case needs only a bridge | A team runs it without the test server |
| 2.6 | The server's build runs the tester. The bridge's build does not | The bridge's build runs the `bridge` case | A change that breaks the case stops the build |
| 2.7 | The onboarding guide proves the installation with one sample | It ends with the tester's commands: install, load, run | A team sees pass or fail for each step |
| 2.8 | HL7's validator runs on the FHIR that the bridge writes from a referral, not on the FHIR it writes from an answer or a result that comes in | It runs on that too, in the bridge's build | 0 errors |

**What the `bridge` case checks**

| Step | From `ohia-test-data` |
|---|---|
| The referral arrives complete, in each of its forms, and the clinician's words are unchanged | `01`, `02`, `03a`, `03b`, `03c` in `360x/uc08-kidney/`. `03c` has no package: the tester packs it |
| What the bridge can not carry over is named in its answer | the same |
| The same referral sent twice is stored once | `01` |
| The dentist's answers go back as 360X, to the practice that sent the referral | The answers start from UC08's FHIR records. The visit's date and time come from `05`, because the records have no `Appointment`. Compared with `04` to `07`: event, order status, patient, referral number and receiver. Message numbers, times and the wording of notes differ |
| A cancellation from the medical practice is read | `08f` |
| A damaged package, a wrong token and a message about another patient are refused | `01` and `08f`, changed by the tester while it runs. The bridge stores nothing from them, and no changed message is saved as a file |

**One referral number.** All of UC08 is `REF-2027-008`, and a bridge refuses a new request under a number that is already in treatment. So the tester gives each form a new number each time it runs, as two of its cases do already, and corrects the package's index to match.

HL7's validator is not part of the tester. The bridge's build runs it.

---

## Decisions

### What OHIA promises

**Decided by the owner on 2026-12-27.** OHIA keeps the rules, the tester and the bridge's code. Fixes come as new versions. Each team runs its own bridge.

**Except at events:** during a Connectathon or an OHIA test, OHIA hosts a bridge for the teams. What that needs is in the [backlog](BACKLOG.md#work-moved-out-of-earlier-sprints), not in this sprint.

### Decided

| Decision | When |
|---|---|
| The packages are published on the bridge repository's GitHub releases. Not in the public registry (PyPI) | 2026-12-27 |
| Sprint 6 is the bridge only. DICOM is [sprint 8 (was 7)](SPRINT_8_PLAN.md), ICD-10 codes are [sprint 9 (was 8)](SPRINT_9_PLAN.md) | 2026-12-27 |
| No new test data. The tester loads, and reloads, the use cases from `ohia-test-data` | 2026-12-27 |
| `ohia-facade-tester` is extended; no separate test kit | 2026-12-27 |
| The tester can also load the use cases into a team's own FHIR server | 2026-12-27 |
| Python only; .NET and Java are out of scope and stay as they were | 2026-12-26 |
| The licence is Apache 2.0 (`ode-360x-adapter` pull request 41) | 2026-12-26 |
| No trial by outside teams: that is what a Connectathon is for | 2026-12-26 |

---

## Not in this sprint

- Test cases beyond the table above: the difficult notes and the faults found in sprints 4 and 5, and messages `08a` to `08e` and `08g`. The bridge's own tests have them.
- A person who reads each expected result against its message. The clinical review does this for the clinical content.
- The independent check as a slice of its own. The rule below replaces it.
- New functions of the bridge. ICD-10 codes are sprint 8.
- Secure email (Direct), which is how 360X really travels. A team needs its own service for that.
- Use with real patients. The bridge is a reference for test data.
- The [clinical review](BACKLOG.md#clinical-review). Until both experts have said yes, the content may not be called clinically reviewed.

## Rules for this sprint

- The live server is updated once, after this sprint: see the [backlog](BACKLOG.md).
- The rules of [sprint 5](SPRINT_5_PLAN.md) stay.
- If the bridge and the tester disagree, HL7's guides and 360X decide, not the code.
- Someone who did not write a slice reviews it, and tries to break it.

## Sprint done when

| # | Done when | Checked on 2026-12-28 |
|---|---|---|
| 1 | The bridge installs from its download on a clean machine, and the tester's `bridge` case passes there | Yes, 16 of 16 steps. The bridge's build follows the guide on Windows, macOS and Linux, and with Docker on Linux. The guide was followed again on Linux, with Python and with Docker, from the [published release 1.0.1](https://github.com/lp-digitalhealth/ode-360x-adapter/releases/tag/v1.0.1) |
| 2 | The tester loads its use cases from `ohia-test-data`, also into an empty FHIR server, and holds no copy of a published file | Yes. All nine sets into an empty HAPI server: 628 records. A second load added none, and without a yes nothing was written. FHIR servers other than HAPI were not tried |
| 3 | HL7's validator shows 0 errors on the FHIR that the bridge writes, also from answers and results that come in (2.8) | Yes, in 69 files. Release 1.0.0 had errors in answers and results. 1.0.1 has none: teams should use 1.0.1 |

What the `bridge` case does not notice is in the tester's README, under "Not compared". For example, it does not notice a sentence that a bridge adds to its own note.

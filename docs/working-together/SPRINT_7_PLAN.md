# Sprint 7: work moved out of earlier sprints

**Status:** a list, started 2026-12-26. Nothing in it has started. It follows [sprint 6](SPRINT_6_PLAN.md).

| # | Work | Why | Done when |
|---|---|---|---|
| 1 | Test the bridge with ONC's own 360X samples (bridge issue 13) | The bridge was tested only with messages that we built from the 360X documents | Each sample is a test, unchanged. A sample that the bridge reads wrongly is fixed or shown to the owner |
| 2 | Update the live server. Follow `UPDATE_LIVE_SERVER.md` word for word: first on a copy, then on the live server | One update after sprint 6, not one for each change (owner, 2026-12-26) | No step is missing from it. Old receipts are still there. The practice's records are loaded again |
| 3 | Push a referral from the live page to its own bridge over public `https` | Never done on the live server | The file appears, and the answer is on the page |

**Where the samples are.** ONC, not HL7, publishes them, in the 360X implementation guide on its wiki: [Transaction Contents](https://oncprojectracking.healthit.gov/wiki/x/jwA0BQ). Each transaction's page has a sample message. Another page there names a sample package, `XDM_SAMPLE.ZIP`. The build sessions can not reach that site: the owner allows `oncprojectracking.healthit.gov`, or saves the files. They are not put in a repository before their terms of use are known.

**Until then,** the onboarding guide says that the bridge was not tested with them.

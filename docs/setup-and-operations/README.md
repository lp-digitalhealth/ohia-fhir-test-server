# Setup and operations

For the **organizer** who installs, runs and updates the OHIA FHIR test server and brings testers onto it, and for developers working on the Java facade.

| Document | What it covers | Who it is for |
|---|---|---|
| [`../../deploy/README.md`](../../deploy/README.md) | Install guide: host, HTTPS, Docker, configuration, build, verify, load the test data, update, rotate the token, troubleshoot | Organizer |
| [`UPDATE_LIVE_SERVER.md`](UPDATE_LIVE_SERVER.md) | Update a running server and run the tester cases against it | Organizer |
| [`TOUR_OF_THE_PAGE.md`](TOUR_OF_THE_PAGE.md) | Walkthrough of every workspace of the `/viewer/` page, with the data to load for each | Organizer, visitor |
| [`ONBOARDING_TESTERS.md`](ONBOARDING_TESTERS.md) | Bring a new tester onto the server, in both directions (they send to us; we send to them), with a checklist | Organizer |
| [`../../facade/README.md`](../../facade/README.md) | Developer README for the Java service: build, test, configuration, endpoint reference by feature, known limits | Developer |
| [`FACADE_BUILD_GUIDE.md`](FACADE_BUILD_GUIDE.md) | How the facade was built, step by step, with the checks and pitfalls | Developer |
| [`../../facade/e2e/README.md`](../../facade/e2e/README.md) | End-to-end and browser checks against real HAPI | Developer |

Testers who want to connect to a running server should start with [`../using-the-reference-server/CONNECTING.md`](../using-the-reference-server/CONNECTING.md). For the plan and the current state of the project, see [`../working-together/PLAN.md`](../working-together/PLAN.md) and [`../working-together/CURRENT_STATE.md`](../working-together/CURRENT_STATE.md).

# OHIA FHIR test server

A running FHIR R4 test server for the **Oral Health Interoperability Alliance (OHIA)** connectathons. It plays the other parties in the Oral Health Data Exchange (ODE) use cases so a participant can bring one system and test against the rest: it sends and receives dental referrals, pulls and serves referral images with ARex, and stands in for a dental plan, a health information exchange and the patient's apps.

> **Synthetic data only.** Never put real patient data on this server or in this repository.

## What it plays

| Use case | This server can play |
|---|---|
| **UC07** Medicaid referral with prior authorization | Referring or receiving dental practice; the dental plan (CDS Hooks CRD, DTR questionnaires, PAS `Claim/$submit`, Provider Access, patient-app claims data); ARex content server |
| **UC04a** teledentistry referral | The in-office practice system that receives the referral and pulls the images from the sender |
| **UC03** medical-to-dental referral through an HIE | The medical sender, the HIE ("Connie"), or the dental receiver, and the Connecticut plan parties |
| **Any** | A plain, token-protected FHIR R4 store at `/fhir`, two read-only US Core 6.1.0 patient charts at `/patient-data/fhir`, and a web page at `/viewer/` that shows what was received and sent, with test suites and CSV export |

## Which part do you need?

| You are | Start here |
|---|---|
| **A participant or integrator** who wants to call the running server | [`docs/using-the-reference-server/`](docs/using-the-reference-server/README.md): quick start, full API reference, ARex image retrieval, sending a UC04a referral |
| **An organizer** who wants to run a server of your own, or onboard testers onto one | [`deploy/README.md`](deploy/README.md) to install it, then [`docs/setup-and-operations/`](docs/setup-and-operations/README.md) |
| **A developer or coding assistant** building it | [`CONTRIBUTING.md`](CONTRIBUTING.md), then [`docs/working-together/`](docs/working-together/README.md) |
| **Someone testing automatically** | The tester repository, [`ohia-facade-tester`](https://github.com/lp-digitalhealth/ohia-facade-tester) |

## How it is put together

```
Internet ── Caddy (HTTPS, shared bearer token) ─┬─ /fhir                    HAPI FHIR (R4) + PostgreSQL
                                                ├─ /ode  /hie  /payer ...   Java facade (this repo, facade/)
                                                ├─ /arex                    ARex content server (own OAuth tokens)
                                                └─ /viewer/                 the web page
```

| Folder | What is in it |
|---|---|
| [`deploy/`](deploy) | Docker Compose file, Caddyfile and the install guide |
| [`facade/`](facade) | The Java 21 / Spring Boot service, its tests and browser checks |
| [`docs/`](docs) | Guides, grouped by audience (see the table above) |
| [`oral-pa-profile/`](oral-pa-profile/README.md) | An interim profile that lets a prior-authorization `Claim` carry CDT codes |

Related repositories, all under [`lp-digitalhealth`](https://github.com/lp-digitalhealth):
[`ohia-test-data`](https://github.com/lp-digitalhealth/ohia-test-data) (the synthetic data the server loads),
[`ohia-facade-tester`](https://github.com/lp-digitalhealth/ohia-facade-tester) (the automated tester),
[`ode-ig`](https://github.com/lp-digitalhealth/ode-ig) (the Implementation Guide the exchange follows) and
[`ode-360x-adapter`](https://github.com/lp-digitalhealth/ode-360x-adapter) (the 360X bridge).

## Status and limits

- It is a **test server**. Access is one shared bearer token, an interim measure; per-client sign-in (SMART Backend Services) is planned.
- Checks on received data are **structural**. Nothing validates against a FHIR profile yet, so a pass is not a conformance result.
- ARex is a **draft** specification (v0.2.0); where it is silent, the server names the gap as a finding instead of refusing.
- The prior-authorization side is a **fixed-answer stand-in**: it approves every well-formed request.

What is built and what is not: [`docs/working-together/CURRENT_STATE.md`](docs/working-together/CURRENT_STATE.md).

## Contributing, security and licence

Every change starts with an issue and goes through a pull request: [`CONTRIBUTING.md`](CONTRIBUTING.md). Security reports: [`SECURITY.md`](SECURITY.md). Licensed under the [Apache License 2.0](LICENSE). The sample radiographs used by the data repository are CC BY 4.0, with attribution in that repository.

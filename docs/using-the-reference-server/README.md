# Using the reference server

For connectathon participants and integrators who need to **call** the running OHIA test server and pull data from it. You will find how to connect, which route to use for what you are doing, and how to fetch a referral's images.

Installing and running the server is covered elsewhere: [deploy/README.md](../../deploy/README.md). Organizer guides are in [../setup-and-operations/](../setup-and-operations/) (for example [ONBOARDING_TESTERS.md](../setup-and-operations/ONBOARDING_TESTERS.md) and [TOUR_OF_THE_PAGE.md](../setup-and-operations/TOUR_OF_THE_PAGE.md)), and the project plan is [../working-together/PLAN.md](../working-together/PLAN.md).

## The documents here

| File | What it is |
|---|---|
| [CONNECTING.md](CONNECTING.md) | The quick start: what the server is, what you need from the organizer, authentication, first calls in curl, PowerShell and Postman |
| [API_REFERENCE.md](API_REFERENCE.md) | Every public route: path, method, auth, request, response and errors |
| [UC04A_SENDING_GUIDE.md](UC04A_SENDING_GUIDE.md) | Sending a UC04a referral with an image manifest to this server, and what your ARex server must serve |
| [AREX_RETRIEVAL_GUIDE.md](AREX_RETRIEVAL_GUIDE.md) | Receiving a referral from this server and fetching its images with ARex |
| [examples/arex_fetch.py](examples/arex_fetch.py) | The script the ARex guide uses (the single maintained copy) |

## Which document do I need?

Start with [CONNECTING.md](CONNECTING.md) if you have not made a first call yet. Then:

| You are... | Read |
|---|---|
| Reading and writing FHIR resources on the shared store | [CONNECTING.md](CONNECTING.md), then [API_REFERENCE.md, section 1](API_REFERENCE.md#1-fhir-store-fhir) |
| Receiving a referral **from** this server and fetching its images | [CONNECTING.md, section 7](CONNECTING.md#7-receiving-a-referral-from-this-server-and-fetching-its-images) (register, then what your endpoint receives), then [AREX_RETRIEVAL_GUIDE.md](AREX_RETRIEVAL_GUIDE.md) |
| Sending a UC04a referral **to** this server | [UC04A_SENDING_GUIDE.md](UC04A_SENDING_GUIDE.md) |
| Sending a UC03 referral through the HIE seat | [API_REFERENCE.md, section 2](API_REFERENCE.md#2-receiving-referrals-from-you) (`POST /hie/connie/fhir`) |
| Reading payer or patient data (prior authorization, provider access, patient access, oral EOBs) | [API_REFERENCE.md, sections 1, 5, 6 and 7](API_REFERENCE.md) |
| Looking at test results as CSV | [API_REFERENCE.md, section 8](API_REFERENCE.md#8-tests-and-results-csv) |
| Running the automated tester against the server | The tester repository, below |

## Related repositories

- **[ohia-facade-tester](https://github.com/lp-digitalhealth/ohia-facade-tester)** is the automated tester. It exercises the server the way a real partner would, and each step carries a plain-language explanation. It reads `BASE_URL` (the server root) and `API_TOKEN` from the environment and has cases for the baseline checks, patient access, the UC04a ARex callback, the payer notice and the UC03 HIE referral. Some cases write to the server and say so; use them on a test server. Its README lists what each case covers and what has not been run.
- **[ohia-test-data](https://github.com/lp-digitalhealth/ohia-test-data)** holds the synthetic test data the server loads (pinned to a specific commit) and the published interaction Bundles you can send. Everything in it is synthetic.

## Conventions used in these guides

- `https://<server-host>` stands for the address the organizer gave you. Replace the whole placeholder, including the angle brackets.
- Commands read `OHIA_BASE` (the server root, no `/fhir`) and `OHIA_TOKEN` (the shared access token). Set them once as shown in [CONNECTING.md, section 4](CONNECTING.md#4-set-your-address-and-token-once).
- "The organizer" is the person running the server. Anything marked organizer-only is not for participants.
- ARex is a **draft** specification (v0.2.0). The test data is synthetic: never send real patient data.

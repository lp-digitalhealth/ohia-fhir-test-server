# Tour of the page (`/viewer/`)

For an organizer or a visitor who wants to see what the server shows. By the end you will have loaded the sample data and opened each workspace of the page, and you will know what each one is for.

The page is a static web page served by the server at `https://<server-host>/viewer/`. It holds no data of its own: every screen is read from the server with the shared access token, which you type once and which stays in that browser tab only. Everything shown is synthetic.

## 1. Before you start

You need the server's address and its access token (`API_TOKEN` in `deploy/.env`; an organizer gives it to visitors privately). The server must be installed and the routes checked: see [`../../deploy/README.md`](../../deploy/README.md), sections 5 and 6.

Quick check from a shell, with the variables loaded as described there (`BASE` and `TOKEN`):

```bash
curl -s -o /dev/null -w "%{http_code}\n" $BASE/provider-access/fhir/metadata
```

Expect `200`. Then:

```bash
curl -s -o /dev/null -w "%{http_code}\n" -H "Authorization: Bearer $TOKEN" $BASE/ode/receipts
```

Expect `200`. If either is not as expected, see the troubleshooting table at the end.

## 2. Open the page

1. Go to `https://<server-host>/viewer/`.
2. Paste the token and click **Load**.
3. Pick a workspace with the **Workspace** buttons at the top: Developer, Referring practice, Medical practice (EHR), Receiving practice, Dental plan, Physician, Family, Story.

## 3. What each workspace is for

Each "load" button fetches synthetic test data from the `ohia-test-data` repository at a pinned commit (see "Load the test data" in the install guide). Press it once per server; the data survives restarts.

| Workspace | What it is | What to click first | What you should see |
|---|---|---|---|
| **Developer** | The tester's view: automated checks, everything received and sent | Opens on **Tests**. Load the UC07 sample first (see Receiving practice), then choose **You send to us** | The sample as one test session with each test passed or skipped (image-pull tests are skipped for a sample because no sender was called). **Report** gives one table; **Export CSV** downloads it. **We send to you** fills in after a referral has been sent to a registered tester. The tests are structural; they do not validate FHIR profiles |
| Developer, other tabs | **Received**, **Send a referral**, **Sent**, **All exchanges** | **Received**, then **Open** a row | The receipt: what arrived, what was checked, findings, and every attachment with its kind |
| **Referring practice** | The sender's side of a referral | Open Joe Castle | **Send this referral**, with **Troubleshoot (nothing is sent)** and **Check this referral** (structural checks and the referral as it would be sent). **Send to a recipient** delivers it inside this server or to a registered partner |
| **Medical practice (EHR)** | A kidney practice whose system does not use FHIR (UC08) | **Load the practice's records**, then open Angela Brooks | Its own record, and **Preview** or **Push referral**: a 360X package to the bridge, which stores it on the FHIR server. Pushing needs the bridge set up: `deploy/README.md`, section 9 |
| Referring practice, **Results returned** | A referral that came back | Beside "Load a sample": **UC07** or **UC04a** | UC07: Joe Castle's closed referral: summary, treatment performed, follow-up plan, images, and a thank-you note under **Messages**. UC04a: Sarah Okonkwo's, with the radiograph after the root canal |
| **Receiving practice** | The treating practice's worklist and patient record | Under "Load a sample": **UC07**, **UC04a** or **UC03 through Connie** | UC07: Joe Castle opens with the referral, requested treatment, tooth chart and radiographs under **Imaging**. UC04a: Sarah Okonkwo, with her two photos. UC03: Timothy Jones, with a route strip showing the pediatric practice, the HIE seat ("Connie") and the dental health center |
| Receiving practice, **Plan's record** | What the dental plan holds about the patient (Provider Access) | Open the tab, then **Load the plan's data** the first time | Coverage from the plan, history lines without dollar amounts, and what this practice asked the plan. For UC04a it says "Not asked": that plan is not played by this server |
| Receiving practice, **Authorization** | Prior authorization from the practice's side (CRD, DTR, PAS) | Open the tab | "Authorization required" with the plan's card and documentation questions, and "No request has been submitted" until one is sent. For UC03, Timothy Jones shows the Connecticut stand-in saying D4341 needs authorization and the two parties that handle a request |
| Receiving practice, **Eligibility & consent** and **Billing** (UC07) | The front desk's and biller's records | Open Joe Castle, then each tab | The coverage re-check, benefits and limits and the guardian's consent; then both practices' claims |
| Receiving practice, **Documents** | Anything a partner attached that is not an image | Open a received referral | PDFs and notes with an **Open** button; images are under **Imaging** with their real pixel size |
| **Dental plan** | The plan's side: referral notices and prior authorization | **Load the sample request**; **Load the Connecticut sample** for UC03 | Notices list (one per referral that told the plan), with **Open**. The sample request shows three approved lines, an authorization number, the clinical note and radiographs. For UC03, the Connecticut request is approved and Timothy's Authorization tab then shows both steps done. The stand-in plan approves every well-formed request in full; it does not review |
| **Physician** | The medical practice's chart in UC03 | **Load the data** on the step bar the first time | Timothy Jones's chart; step 4 shows the dentist's summary. A replay of published data, not a live exchange |
| **Family** | A member's phone app | **Load the plan's data** the first time (Joe Castle); step buttons 1 to 5 (Timothy Jones) | Joe: the claims read from the plan, what is owed, and the prior authorization number on the treatment claim. Timothy: referral updates at the steps that produce them |
| **Story** | UC07 step by step, for someone who does not read FHIR | Open it | Six steps, each saying what happens with the exchange, how it is commonly done without it, and which workspace shows it. Fixed text; it loads no data |

## 4. What a sample is, and is not

**UC07**, **UC04a** and **UC03 through Connie** under "Load a sample" put this server's own copy of a referral on the receiving side so the screens have a full record. It is not an exchange: no partner sent it and no images were pulled from a sender. The receipt says so (finding `SAMPLE_LOADED_LOCALLY`), and the developer check "the images could be asked for from the sender" reads "not checked". A referral that a partner really sends appears in the same list and is checked in full.

The UC07 radiographs are real, watermarked sample radiographs (not the patient's). So are the UC04a radiograph and its two photos: sample images from open research datasets. The photos show healthy teeth, not Sarah's pulpitis.

If the alerts bar of Joe Castle does not show "Medical history: Asthma", the server still holds an older referral: reload it with `POST /ode/admin/seed?useCase=uc07`, then load the sample again.

## 5. Sending a real referral instead of a sample

A partner, or the `ohia-facade-tester` harness, can post to `https://<server-host>/ode/receive/uc07` (or `uc04a`), or to the HIE seat at `/hie/connie/fhir`. See [`../using-the-reference-server/CONNECTING.md`](../using-the-reference-server/CONNECTING.md) and [`ONBOARDING_TESTERS.md`](ONBOARDING_TESTERS.md).

## 6. If something does not work

| Symptom | Likely cause | What to look at |
|---|---|---|
| A "Load" button shows an error about fetching | The server cannot reach `raw.githubusercontent.com`, or the pinned commit is not there | The message on the page; the pin named in the install guide's loader table |
| "Plan's record" says the plan returned nothing | The Provider Access data is not loaded, or the referral carries no practice NPI | The lines under "What this practice asked the plan" |
| The practice view is empty after loading the sample | HAPI refused the referral | `docker compose logs facade --tail 80` |
| Anything under `/provider-access/`, `/payer/` or `/hie/` answers 404 or 401 from Caddy | Caddy was not recreated after an update | `docker compose up -d --force-recreate caddy`, then `docker compose logs caddy --tail 50` |
| A workspace is blank after a restart | The data was not loaded on this install, or the token was not entered | Click **Load** at the top, then the workspace's load button |

## Not yet verified

The walkthrough follows the page's code and the facade's endpoints. A full manual pass through every workspace on a freshly installed server has not been recorded; if a step differs from what you see, treat it as a defect in this page and report it.

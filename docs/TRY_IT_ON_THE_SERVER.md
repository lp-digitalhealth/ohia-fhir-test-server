# Try it on the server: step by step

For the organizer. How to put the current build on the VM and see every workspace of the page with data in it. Written 2026-11-30 from the code and from sandbox runs; **the steps on the VM itself have not been run**, so treat the first pass as a test and note what differs.

You need: a shell on the VM in the repository folder, and the shared access token (`API_TOKEN` in `deploy/.env`).

## 1. Update and rebuild (about 5 minutes)

```bash
cd deploy
git pull
docker compose build facade
docker compose up -d
docker compose up -d --force-recreate caddy
docker compose ps
```

The last line should show `hapi`, `db`, `caddy` and `facade` running. Recreating Caddy is needed because this build adds a route (`/provider-access/fhir`).

## 2. Check the server answers (1 minute)

Replace `HOST` with the server's hostname and `TOKEN` with the access token.

```bash
curl -s -o /dev/null -w "%{http_code}\n" https://HOST/provider-access/fhir/metadata
curl -s -o /dev/null -w "%{http_code}\n" https://HOST/provider-access/fhir/Patient
curl -s -o /dev/null -w "%{http_code}\n" -H "Authorization: Bearer TOKEN" https://HOST/ode/receipts
```

Expect `200`, `401`, `200`.

For the prior-authorization build, also check the two new open addresses and one closed one:

```bash
curl -s -o /dev/null -w "%{http_code}\n" $PUBLIC_BASE_URL/cds-services
curl -s -o /dev/null -w "%{http_code}\n" $PUBLIC_BASE_URL/payer/fhir/metadata
curl -s -o /dev/null -w "%{http_code}\n" $PUBLIC_BASE_URL/payer/fhir/Questionnaire
```

Expect `200`, `200`, `401`. (`set -a; . ./.env; set +a` first, so `$PUBLIC_BASE_URL` is set.) If the first is not 200, the Caddy route is wrong: send the output of `docker compose logs caddy --tail 50`.

## 3. Open the page

Go to `https://HOST/viewer/`, paste the token, click **Load**.

## 4. Fill each workspace

| Workspace | What to click | What you should see |
|---|---|---|
| **Receiving practice** | **UC07** under "Load a sample" (top of the list) | Joe Castle opens: referral, requested treatment (D3320, D2950, D2740), tooth chart with #4 marked, two radiographs under Imaging |
| Receiving practice, **Plan's record** tab | The tab, then **Load the plan's data** the first time | Three requested procedures "not in the plan's history", coverage from the plan, seven history lines with no dollar amounts, six calls listed |
| **Dental plan** | Nothing more | One referral notice for Joe Castle; **Open** shows the referral it is about |
| Receiving practice, **Authorization** tab | The tab | "Authorization required", the plan's card, the eight documentation questions, and "No request has been submitted" |
| **Dental plan**, prior authorization | **Load the sample request** | Joe Castle's request: three lines "A1 Certified in total", number TX-DQ-PA-2026-061204, the clinical note and two radiographs |
| **Family**, Joe Castle | **Load the plan's data** on the phone the first time | You owe $0.00; two claims; the prior authorization number on the treatment claim |
| **Physician** | **Load the data** on the step bar the first time | Timothy Jones's chart; step 4 shows the dentist's summary |
| **Family**, Timothy Jones | Step buttons 1 to 5 | Updates appear at steps 1 and 4 only |
| **Developer** | **Received**, then **Open** the UC07 row | The receipt, with a finding `SAMPLE_LOADED_LOCALLY` |

Each "Load" button fetches synthetic test data from the `ohia-test-data` repository on GitHub at a pinned commit. It needs to be clicked once per server; the data survives restarts.

### The Referring practice workspace (sending)
Choose **Referring practice** and open Joe Castle. Under **Send this referral**: **Troubleshoot (nothing is sent)**, then **Check this referral**, shows 14 checks and the referral as it would be sent. **Send to a recipient** with "This server's receiving practice" delivers it inside this server; **Open it at the receiving practice** shows it arrive. A registered partner appears in the same list once the organizer has added it to the registry.

### A referral that came back
In **Referring practice**, under **Results returned**, press **Load the UC07 result sample**. Joe Castle's closed referral opens: summary, treatment performed, follow-up plan, images, and the thank-you note in its own "Messages" block.

### Front desk and billing
Open Joe Castle in **Receiving practice**. **Eligibility & consent** shows the coverage check, benefits and limits, and Linda Castle's consent. **Billing** shows both practices' claims. If the alerts bar does not show "Medical history: Asthma", the server still holds the older referral: reload it with `POST /ode/admin/seed?useCase=uc07`, then load the sample again.

### Prior authorization in UC03
Open Timothy Jones in **Receiving practice** (load "UC03 through Connie" first) and choose **Authorization**: the Connecticut stand-in answers that D4341 needs authorization and shows the two parties that handle a request. In **Dental plan**, press **Load the Connecticut sample**; the request is approved, and Timothy's Authorization tab then shows both steps done.

### Documents a partner sent (PDFs and notes)
Open a received referral in **Receiving practice**. Images are under **Imaging**, each with its real pixel size; anything else a partner attached, such as a PDF, is under **Documents** with an **Open** button. The Developer's **Received** tab lists every attachment with its kind.

### UC04a (teledentistry referral)
In **Receiving practice**, under "Load a sample", press **UC04a**. Sarah Okonkwo opens with her two photos under Imaging. Her plan is Aetna, which this server does not play, so the Plan's record and Authorization tabs say "Not asked".

### A referral through the HIE (UC03)
In **Receiving practice**, press **UC03 through Connie** under "Load a sample". Timothy Jones opens, with a Route strip showing the pediatric practice, Connie and the dental health center. A partner sends its own by posting a referral Bundle to `/hie/connie/fhir` on this server with the access token.

### The developer's Tests tab
The Developer workspace opens on **Tests**. After you load the UC07 sample (above), choose **You send to us**: the sample shows as one test session with each test marked pass or skipped (the image-pull tests are skipped for the sample, because no sender was called). **Report** in the left rail gives one table; **Export CSV** downloads it for sharing. **We send to you** fills in once a referral has been sent to a registered tester (section 7). These tests are structural; they do not validate against FHIR profiles.

## 5. What the sample is, and is not

**UC07** under "Load a sample" puts this server's own copy of the UC07 referral on the receiving side so the screens have a full record. It is not an exchange: no partner sent it and no images were pulled from a sender. The receipt says so, and the developer's check "the images could be asked for from the sender" reads "not checked". A referral a partner really sends appears in the same list and is checked in full.

## 6. If something does not work

| Symptom | Likely cause | What to send |
|---|---|---|
| A "Load" button shows an error about fetching | The VM cannot reach `raw.githubusercontent.com`, or the pinned commit is not there yet | The message on the page |
| "Plan's record" says the plan returned nothing | The Provider Access data is pinned to a commit of an unmerged data PR, or the referral carries no practice NPI | The six lines under "What this practice asked the plan" |
| The practice view is empty after loading the sample | HAPI refused the referral | `docker compose logs facade --tail 80` |
| Anything under `/provider-access/` answers 404 from HAPI | Caddy was not recreated | `docker compose logs caddy --tail 50` |

## 7. Sending a real referral instead

A partner, or `ohia-facade-tester`, can post to `https://HOST/ode/receive/uc07`. The tester's `payer-notice` case sends a small labelled referral (no clinical detail, no images) and checks the plan's notices; its `arex-callback` case sends the UC04a sample and tests the image callback, and needs a publicly reachable receiver. **The tester cannot yet send the full UC07 sample with radiographs.**

# Onboarding a new tester

For the **organizer**: the person who runs the server and brings a new tester (a vendor, a clinic system, a payer) onto it. Read this once the server is up ([`../../deploy/README.md`](../../deploy/README.md)). By the end you will have a tester connected in one of two directions, with a first successful exchange and a record of it.

Terms are explained as they come. Commands assume a shell on the server host, in `deploy/`, with the settings loaded once:

```bash
cd ohia-fhir-test-server/deploy
```

```bash
set -a; . ./.env; set +a
```

```bash
BASE=$PUBLIC_BASE_URL
```

```bash
TOKEN=$API_TOKEN
```

## 1. Choose the direction

A tester connects in one of two ways. Decide which one applies first.

| | **A. The tester sends to us, and we call back** | **B. We send to the tester, and they call us** |
|---|---|---|
| Example | UC04a: a teledentistry platform sends a referral; this server plays the in-office practice. UC03 through the HIE seat is the same shape | UC07: this server sends a referral; the tester plays the receiving dentist |
| The tester calls | `POST /ode/receive/uc04a` (or `/uc07`, or `/hie/connie/fhir` for UC03) on this server, with the shared token | its own endpoint, which we call |
| The ARex call (image fetch) | **We** call **their** ARex server, signing with **our** key | **They** call **our** ARex server, signing with **their** key |
| What you register | Nothing on our side. The tester registers **us** at their server | The tester **in `facade/config/clients.json`** (their key, their organization, where we may send) |
| Where you read the result | The receipt in `/viewer/` or `GET /ode/receipts` | The delivery log, `GET /ode/sends` |

**ARex** is the draft standard for sharing images and documents: the referral carries a small manifest (a list), and the receiver pulls the actual files from the sender's server with a short-lived token. "Calling back" means that pull.

Sections 3 to 5 cover direction A; section 6 covers direction B.

## 2. Check the server first

Run the tester harness (`ohia-facade-tester`, a separate repository) against your own server first. It tests the server the way a tester would, so a pass means a tester can reach it and is turned away when they should be.

```bash
export BASE_URL=$BASE
```

```bash
export API_TOKEN
```

```bash
python -m tester run --case baseline
```

All steps of the `baseline` case should pass. The ones that matter for onboarding:

| Step | What it proves for a new tester |
|---|---|
| B02, B03, B04 | Without a token the server says 401, with the right one it answers, with a wrong one it says 401 |
| B07 | The facade (the part that receives and calls back) is running |
| B08 | Our ARex discovery document points at the real public address, not `localhost` |
| B09 | Our public key is published and no private key is exposed |
| B14 | `/ode/identity` tells a tester our client id, algorithm and key address |

If a step fails, the report says why. Fix it before onboarding anyone. If you do not have the harness, use the checks in section 6 of the install guide instead.

## 3. Direction A, step by step

### A1. Collect what you need from the tester

Copy this sheet into your notes and fill it in.

| Item | Value |
|---|---|
| Organization and contact | |
| Role they play (UC04a platform, or other) | |
| Their ARex base URL (everything before `/Binary/` in their image links) | `https://...` |
| Their ARex discovery address (usually `<base>/.well-known/smart-configuration`) | |
| Their person who can register our key at their authorization server | |
| Which server they will send from (so you know whom to expect in `/viewer/`) | |

Their image URLs must be `https` and on a public address. A name that does not resolve (like the sample data's `meridian-teledental.example.org`) cannot be called back.

### A2. Give the tester what they need

Send through a private channel, not mailing lists or issue trackers:

1. **The base URL** (`https://<server-host>`) and the receive address `https://<server-host>/ode/receive/uc04a`.
2. **The shared token.** It gives full read and write access to this server's test data, so treat it like a password. Rotate it afterwards if it was shared somewhere broad (section 7).
3. **Our identity**, which is not secret. A tester needs it to register us:

   ```bash
   curl -s -H "Authorization: Bearer $TOKEN" $BASE/ode/identity
   ```

   It gives our client id, the signing algorithm (RS384) and the address of our public key (`/arex/jwks.json`, open, no token).
4. **[`UC04A_SENDING_GUIDE.md`](../using-the-reference-server/UC04A_SENDING_GUIDE.md)** and [`CONNECTING.md`](../using-the-reference-server/CONNECTING.md): what to send and what their ARex server must serve.

### A3. The tester registers us

This happens on **their** side; you cannot do it for them. They add our client id and public key (or the key address) to their authorization server so our token request is accepted. Ask them to confirm in writing.

### A4. The tester checks their connection

Anyone can run the same harness from their own machine, with the base URL and token you gave them:

```bash
python -m tester run --case baseline
```

If B03 passes for them, their token and network path work. This avoids a first-send failure that is really a typo in a token.

### A5. The first send

The tester sends their interaction 1 Bundle. For a tester using a shell, with `BASE` and `TOKEN` set to the values you gave them:

```bash
curl -X POST "$BASE/ode/receive/uc04a" -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/fhir+json" --data-binary @interaction-01-bundle.json
```

**What they get back at once:** HTTP `200` and a standard FHIR `transaction-response` Bundle (a failure is an `OperationOutcome`; see the troubleshooting table). The image callback has not happened yet. The response headers say where the result will be: `Link: <.../ode/receipts/{id}>; rel="receipt"` and `X-Receipt-Id`.

For your own scripts, `?wait=true` makes the server wait for the callback and answer with the finished receipt (plain JSON, not FHIR). A real tester should not use it.

Then open `$BASE/viewer/`, enter the token and look at the **Received** tab, or:

```bash
curl -s -H "Authorization: Bearer $TOKEN" $BASE/ode/receipts
```

### A6. Decide whether the callback worked

A receipt is the result of one send. It is a result even when the callback failed, so read it rather than looking only for an error code.

**Check `state` first.** `pending`: the callback is still running and the images are not there yet; refresh in a minute. `complete`: it finished (successfully or not; read the rest). `failed`: the callback crashed. `interrupted`: the server restarted during it. In both of the last two the referral is stored but no images were saved, and the findings say so.

The callback worked when the receipt shows:

- `state: "complete"`;
- `accepted: true`: we stored the payload;
- `stoppedBecause` empty: the pull did not stop early;
- every object `status: "saved"` (we save an image only after its size and SHA-256 match what the tester declared);
- the images open in the viewer (`viewable: true`);
- no `TOKEN_REFUSED`, `MANIFEST_NOT_CURRENT` or `DIGEST_MISMATCH` among the findings.

Some findings are normal while ARex is a draft. `SIGNATURE_PLACEHOLDER` and `SIGNATURE_NOT_VERIFIED` appear whenever the manifest signature is a placeholder, because this server does not verify manifest signatures yet.

### A7. UC03 through the HIE seat (variant)

A tester that sends UC03 referrals posts a Bundle to `$BASE/hie/connie/fhir` with the shared token. The seat records who sent it and who it is for, and passes it on unchanged: to this server's own receiving side, or to a registered tester whose entry in `clients.json` maps `uc03` to the recipient organization in `organizationsByUseCase`. The custody log is `GET /ode/hie/routes`.

## 4. Troubleshooting a direction-A send

| What you see | Likely cause | What to do |
|---|---|---|
| `401` on the send | Wrong or missing token, or `bearer` in lowercase | The header must be exactly `Authorization: Bearer <token>` |
| `413` | Payload over 10 MB | Send smaller images. The body is an `OperationOutcome` |
| `422` | Not a transaction Bundle | The file is the wrong shape; the `OperationOutcome` `diagnostics` says why |
| `502` with `HAPI-0507` in the diagnostics | The running HAPI does not have the reference settings in `deploy/docker-compose.yml`, which accept references to other servers | Run `docker compose up -d`. See `UC04A_SENDING_GUIDE.md`, section 2 |
| Receipt `state` stays `pending` for several minutes | The sender's ARex server is slow or not answering; each call can wait up to a minute | Wait, then read the findings. The tester already has its answer: the referral is stored |
| `HOST_NOT_FOUND` | Their ARex host name does not resolve | They need a real public name. Nothing was contacted |
| `UNSAFE_URL_REFUSED` | A URL was not https, not public, or on a different origin than their ARex base | They fix the URLs |
| `TOKEN_REFUSED` | Their server rejected our token request | Almost always step A3 is not done, or they registered the wrong key. Ask them to check our client id and key address |
| `TOKEN_ENDPOINT_NOT_DISCOVERED` or `AUTHORIZATION_DETAILS_TYPE_ADJUSTED` | Their discovery document differs from what we assume | The ARex draft is silent on this. Read the finding text and compare with the sending guide |
| `DIGEST_MISMATCH` or `SIZE_MISMATCH` | The file they serve is not the one their manifest describes | They fix the manifest or the file. Nothing was saved |
| `MANIFEST_NOT_CURRENT` | Their published manifest is not marked `current` | They fix it. The pull stopped |

For anything not in the table, the finding codes are listed in `UC04A_SENDING_GUIDE.md`, section 6; the server log is `docker compose logs --since 30m -t facade`.

## 5. Direction B: we send to the tester

Use this when the tester receives referrals from us (UC07, UC04a, or UC03 to a partner), or only pulls from our ARex server.

1. **Get their public key** as a JWK set (their authorization key, algorithm RS384). Never ask for or accept a private key.
2. **Add them to `facade/config/clients.json`** on the host. Copy `facade/config/clients.example.json` first if the file does not exist. It is not in git, and the facade re-reads it when it changes (no restart). A malformed file is refused as a whole, so keep a copy of the last good file before you edit.

   | Field | What to put |
   |---|---|
   | `clientId` | A short unique name for them |
   | `requestingOrganization` | The organization they play. UC07: `Organization/org-restorative-dental-tx` |
   | `organizationsByUseCase` | Only if they play a different organization in another use case, for example `{"uc04a": "Organization/org-barton-springs-dental"}` or, for UC03, `{"uc03": "Organization/org-gainwell"}` |
   | `allowedTargetPrefixes` | Where we may send. `https` only, for example `https://tester.example.org/fhir`. A send to any other address is refused |
   | `jwks` | Their public key set |

3. **Check it** with `GET /ode/clients` (shared token): their client id should be listed. The page at `/viewer/` also lists them under **Send a referral**.

   ```bash
   curl -s -H "Authorization: Bearer $TOKEN" $BASE/ode/clients
   ```

4. **Load the data once.** For UC07: `POST /ode/admin/seed`. For UC04a: `POST /ode/admin/seed?useCase=uc04a`. The full list of loaders is in the install guide, section 8.

   ```bash
   curl -s -X POST -H "Authorization: Bearer $TOKEN" $BASE/ode/admin/seed
   ```

5. **Send** from the page (**Send a referral**), or:

   ```bash
   curl -s -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d '{"clientId":"<their id>","targetBaseUrl":"https://<their server>/fhir"}' $BASE/ode/send
   ```

   Add `"useCase":"uc04a"` to the body for UC04a (UC07 is the default). To troubleshoot without sending, `POST /ode/send/preview?useCase=...` builds the referral and runs structural checks.

6. **Read the delivery log:**

   ```bash
   curl -s -H "Authorization: Bearer $TOKEN" $BASE/ode/sends
   ```

7. **Their callback** is the tester pulling images from `$BASE/arex/...` with a token they request from us. They need our discovery document, which is open: `$BASE/arex/.well-known/smart-configuration`. Their guide is [`AREX_RETRIEVAL_GUIDE.md`](../using-the-reference-server/AREX_RETRIEVAL_GUIDE.md); the receive-side summary is in [`CONNECTING.md`](../using-the-reference-server/CONNECTING.md).

The image link in a manifest only works for the organization named as its requester, and only until it expires (30 days by default) or is retracted (`POST /ode/manifests/{id}/retract`). A tester that gets `404` on an image is, by design, not told whether the image does not exist or is not theirs.

## 6. A checklist to keep for each tester

| Done | Step |
|---|---|
| | Server healthy: `baseline` passes |
| | Sheet in A1 filled in (direction A) or key and prefixes collected (direction B) |
| | Base URL, receive address and token sent privately |
| | Our identity and the guides sent |
| | Tester confirms they registered our client id and key (A) / `GET /ode/clients` lists them (B) |
| | Tester ran `baseline` from their side: B03 passes |
| | First exchange made; receipt (A6) or delivery log (B) read |
| | Every image `saved`, none of the failure findings |
| | Date, tester and receipt id written down |

## 7. Keeping access under control

- **One shared token** protects the whole server for now. Anyone who has it can read and change everything. Keep a list of who has it.
- **To rotate it** (if it was shared too widely, or when a tester leaves): edit `API_TOKEN` in `deploy/.env`, run `docker compose up -d`, and give the new token to everyone still testing. The old token stops working at once. See [`../../deploy/README.md`](../../deploy/README.md), section 11.
- **To remove a direction-B tester:** delete their entry from `facade/config/clients.json`. They can no longer get an ARex token or be sent to.
- **To remove a direction-A tester:** there is nothing to unregister on our side. Rotate the token if they should lose access, and ask them to remove our client id from their server.
- The shared token is an interim measure; when per-client login replaces it, the token steps in this guide will change (see [`../working-together/PLAN.md`](../working-together/PLAN.md)).

## Not yet verified

- No external tester has been recorded completing either direction on a live host; the receive path and the callback have been exercised with an independent stand-in sender (see [`../working-together/CURRENT_STATE.md`](../working-together/CURRENT_STATE.md)).
- The harness's `arex-callback` case plays a sender with sample data; a real tester's callback is still checked by reading the receipt (step A6).
- The ARex draft (v0.2.0) leaves several wire details open (discovery, the `authorization_details` type, manifest signatures). Expect to adjust to each tester and record what you learn.

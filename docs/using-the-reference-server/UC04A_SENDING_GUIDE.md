# UC04a: sending a referral with an image manifest to this server

For testers who play the **platform** (Meridian) in UC04a. This server plays the **in-office practice system** (Barton Springs): it receives your interaction 1 payload, stores it, then pulls the intraoral photos from **your** ARex server and shows you the result.

At the end you will have sent a referral, read its receipt, and know what each finding means and what your ARex server has to serve.

ARex is a **draft** specification (v0.2.0). It is silent on several wire details; where this guide says "assumed", that is how this server reads the draft, and a mismatch shows up as a named finding rather than a silent failure.

**What has been tested:** the receive flow is covered by the server's automated end-to-end tests and by the `arex-callback` case of [ohia-facade-tester](https://github.com/lp-digitalhealth/ohia-facade-tester), which plays a sender against the server code. It has not been confirmed against an independent partner's ARex server.

The same endpoint also accepts a UC07 referral (`/ode/receive/uc07`). The mechanics are identical; for UC07 this server plays `Organization/org-restorative-dental-tx`, and a manifest that names another requesting organization raises `REQUESTING_ORG_MISMATCH`.

## 1. Before you start

1. **Server address and token** from the organizer. Set them once (replace the text in angle brackets, including the brackets):

   ```bash
   export OHIA_BASE="https://<server-host>"       # the server root: no /fhir at the end
   export OHIA_TOKEN="<your-token>"
   ```

   PowerShell: `$env:OHIA_BASE = "https://<server-host>"` and `$env:OHIA_TOKEN = "<your-token>"`. More in [CONNECTING.md](CONNECTING.md#4-set-your-address-and-token-once).
2. **Register this server with your ARex server** (section 4), so it can authenticate when it calls back.
3. **Content URLs that this server can reach**: `https`, on a public address with a name that resolves. The sample data's `meridian-teledental.example.org` does not resolve, so it raises `HOST_NOT_FOUND` and nothing is pulled.

## 2. Send the referral

One request:

```bash
curl -X POST "$OHIA_BASE/ode/receive/uc04a" \
  -H "Authorization: Bearer $OHIA_TOKEN" \
  -H "Content-Type: application/fhir+json" \
  --data-binary @interaction-01-bundle.json
```

- The body is the UC04a interaction 1 **transaction Bundle** with the ARex manifest embedded: a manifest `List` (profile `arex-manifest`), one `DocumentReference` per image (profile `arex-content-entry`) and the manifest `Provenance`. Maximum 10 MB.
- **References inside the Bundle** may be ordinary relative references (`Patient/patient-sarah-okonkwo`) or full addresses under `$OHIA_BASE/fhir/`. If your app was given `.../ode/receive/uc04a` as a "FHIR base" and wrote full addresses under that, they are accepted too (declared as ours). References to other servers (for example the full address of a resource on your own server) are accepted and kept as given: the server does not fetch or check them. Manifest links to your own ARex server are not references and are not affected.
- **Success is `200` at once**, with a FHIR `transaction-response` Bundle (HAPI's own answer to storing your Bundle). It does **not** wait for the image callback, so a slow ARex server cannot make your request time out.
- **Where the callback's result goes:** the response headers `Link: <$OHIA_BASE/ode/receipts/{id}>; rel="receipt"` and `X-Receipt-Id: {id}`. Then `GET /ode/receipts/{id}` with the shared token.
- Scripts that want the finished receipt in the reply can add `?wait=true`. That waits for the pull and answers with the receipt as plain JSON (not FHIR).

| Status | Meaning | Nothing stored? |
|---|---|---|
| `200` | Stored; the callback runs after this answer | stored |
| `401` | Missing or wrong shared token | yes |
| `413` | Over 10 MB | yes |
| `415` | `Content-Type` is not `application/json` or `application/fhir+json` | yes |
| `422` | Not a transaction Bundle (or not valid JSON) | yes |
| `502` | HAPI refused the Bundle for a reason the server cannot work around (read the `diagnostics`); no pull | yes |

`413`, `422` and `502` are FHIR `OperationOutcome`s (`application/fhir+json`) whose `issue[0].diagnostics` says why.

## 3. What the server does, in order

Steps 1 and 2 happen before the answer is sent; steps 3 and 4 after it.

1. Validates the Bundle and finds the manifest(s), the entries and the referral id (`urn:ohia:referral-id`).
2. Stores the Bundle in HAPI exactly as received. If HAPI refuses it only because of a `Subscription` (HAPI 8.12 needs a `backport-filter-criteria` extension that the UC04a data does not carry), it stores everything else and reports `SUBSCRIPTION_NOT_STORED`.
3. Pulls the images from **your** ARex server (what it needs is in the next table).
4. Saves the receipt and every digest-verified image. Only verified bytes are ever saved.

### What your ARex server must serve

The base is taken from the entries' content URLs: everything before `/Binary/`. For `https://you.example.org/arex/Binary/arex-entry-photo-1` the base is `https://you.example.org/arex`.

| Step | Request | Assumption |
|---|---|---|
| Discover | `GET <base>/.well-known/smart-configuration`, else `GET <origin>/.well-known/smart-configuration` | The draft does not say. The server reads `token_endpoint` and, if present, `authorization_details_types_supported`. |
| Token | `POST <token_endpoint>`, `grant_type=client_credentials`, `client_assertion_type=...jwt-bearer`, `client_assertion=<RS384 JWT>`, `scope=system/List.r system/DocumentReference.r system/Provenance.r system/Binary.r`, `authorization_details=[{"type":"arex-manifest","manifest":"<manifest id>"}]`. One token per manifest. | The type defaults to `arex-manifest`; if you advertise others and not that one, the server uses your first (`AUTHORIZATION_DETAILS_TYPE_ADJUSTED`). |
| Published manifest | `GET <base>/List/<manifest id>` with the token | If its `status` is not `current` the pull **stops** (arex-39). If it is missing the pull continues and reports `PUBLISHED_MANIFEST_UNAVAILABLE`. |
| Each image | `GET <content url>` with the token, `Accept` the declared type | Size and SHA-256 are verified; a mismatch is not saved. One new token is requested after a `401`. |

The assertion this server signs: `iss` = `sub` = its client id, `aud` = your token endpoint exactly as you advertise it, 2-minute `exp`, a fresh `jti`, header `kid`. A transport error on the token request is retried once with a new assertion.

Every URL must be `https`, on a public address, and on **your ARex base's origin**. Redirects are never followed. Limits: 20 objects, 10 MB per object, 50 MB per receipt.

**Several manifests in one payload** (for example one for images and one for a PDF) are supported. Each is pulled on its own: its own token, its own published-manifest check, its own objects. A content entry belongs to the manifest whose list names it (item references may be relative or absolute). Non-image files are saved and offered as a download, never shown inline. If one manifest stops (retracted, token refused), the others are still pulled.

References may be relative or absolute (`Organization/x` or `https://your-server/fhir/Organization/x`): the requesting organization and the manifest a Provenance targets are compared by type and id.

## 4. Register this server with your authorization server

Ask the organizer for this server's identity, or read it yourself:

- Identity: `curl -s -H "Authorization: Bearer $OHIA_TOKEN" "$OHIA_BASE/ode/identity"` returns the client id, algorithm, key id and the address of the public key. The defaults are client id `ohia-test-server`, algorithm `RS384`, `kid` `ohia-server-1`; the response is authoritative.
- Public key: `GET $OHIA_BASE/arex/jwks.json` (open, public half only).

Register that client id and key (or the JWKS URL) in your authorization server before you send.

## 5. Read the result

- **Browser:** `$OHIA_BASE/viewer/`. Type the shared token (kept in that tab only). It lists receipts and shows findings, per-image results and the images.
- **API (shared token):**

  ```bash
  curl -s -H "Authorization: Bearer $OHIA_TOKEN" "$OHIA_BASE/ode/receipts"
  curl -s -H "Authorization: Bearer $OHIA_TOKEN" "$OHIA_BASE/ode/receipts/<id>"
  ```

  Also `GET /ode/receipts/{id}/images/{fileKey}` and `/attachments/{fileKey}`. The routes are in [API_REFERENCE.md, section 2](API_REFERENCE.md#2-receiving-referrals-from-you).
- **Check `state` first.** `pending` means the callback is still running and the images are not there yet. `complete` means it finished, successfully or not: read `findings`, `stoppedBecause` and each object's `status`. `failed` means the callback crashed; `interrupted` means the server restarted during it. In both cases the referral is stored and no images were saved.
- Images are served inline only if the bytes really are JPEG or PNG; anything else is a download.
- Per-test results as a CSV: [API_REFERENCE.md, section 8](API_REFERENCE.md#8-tests-and-results-csv).

The callback worked when the receipt shows `state: "complete"`, `accepted: true`, an empty `stoppedBecause`, and every object `status: "saved"`.

## 6. Findings

Each finding has a code, a spec reference where one exists, and a sentence. The server never refuses to act on a gap it could still work through; it names it. Codes that stop the pull are marked.

| Code | Meaning |
|---|---|
| `SIGNATURE_PLACEHOLDER` / `SIGNATURE_NOT_VERIFIED` | **The manifest signature is not verified** (arex-8): this server does not check signatures yet. The draft defines the signing form (FHIR Canonical JSON); the key source is not settled. A placeholder, empty or non-JWS signature is named; a present one is reported as not verified. Expected while ARex is a draft. |
| `MANIFEST_EXPIRED_PER_PAYLOAD` | The embedded expiry has passed (arex-26). The pull is still tried; you decide. |
| `MANIFEST_EXPIRY_UNREADABLE`, `MANIFEST_EXPIRY_MISSING` | No usable `arex-expires`. |
| `REQUESTING_ORG_MISMATCH` | The manifest's requesting organization is not the one this server plays (`Organization/org-barton-springs-dental` for UC04a). |
| `NO_AREX_MANIFEST` | The payload has no manifest with content entries; stored, nothing to pull. |
| `NO_OBJECTS` (stops) | The manifest has no content entries to pull. |
| `ENTRY_INCOMPLETE`, `ENTRY_ID_SANITIZED` | An entry lacks an id, url or SHA-256 (not pulled), or its id was not a safe file name (stored under a safe one). |
| `ENTRY_NOT_IN_A_MANIFEST` | The payload has several manifests and none lists this content entry, so there is no token to pull it with. Not pulled. |
| `SUBSCRIPTION_NOT_STORED` | HAPI refused the `Subscription`; the rest was stored. |
| `HOST_NOT_FOUND` (stops) | The host name in your content URLs does not resolve. Nothing was contacted. |
| `UNSAFE_URL_REFUSED` (stops, or per object) | A URL was not `https`, not public, not on your base's origin, or not under your base. |
| `TOKEN_ENDPOINT_NOT_DISCOVERED` (stops) | No SMART discovery document with a `token_endpoint` at either address in section 3. |
| `AUTHORIZATION_DETAILS_TYPE_ADJUSTED` | You advertise a different `authorization_details` type; the server used yours. |
| `TOKEN_REFUSED` (stops) | You refused the token request (or the answer had no `access_token`). |
| `TOKEN_REQUEST_RETRIED` | The first token request failed in transport; a fresh assertion succeeded. |
| `MANIFEST_NOT_CURRENT` (stops) | Your published manifest's `status` is not `current`. |
| `PUBLISHED_MANIFEST_UNAVAILABLE`, `PUBLISHED_MANIFEST_DIFFERS` | The published manifest could not be read, or its entries, expiry or requesting organization differ from the embedded copy (the published one is authoritative). |
| `OBJECT_TOO_LARGE`, `OBJECT_LIMIT` | An object is over 10 MB or the receipt over 50 MB (skipped); more than 20 objects (the rest skipped). |
| `SIZE_MISMATCH`, `DIGEST_MISMATCH`, `TRANSFER_ERROR` | An image failed a check or the transfer failed; it was not saved. The others continue. |
| `CONTENT_TYPE_MISMATCH` | The declared type differs from what the bytes are (JPEG, PNG, PDF or plain text); the server handles it as what the bytes are. |
| `ATTACHMENT_KIND_NOT_RECOGNISED` | The bytes are not JPEG, PNG, PDF or plain text. Saved, offered as a download, never opened by the page. |
| `PULL_FAILED`, `PULL_INTERRUPTED` | The callback crashed, or the server restarted during it. The referral is stored; no images were saved. |

An object whose request returned an HTTP error has `status: "http-<code>"` on its receipt entry (for example `http-404`) without a separate finding.

## 7. Troubleshooting

| You see | Likely cause | What to do |
|---|---|---|
| `401` on the send | Wrong or missing token, or `bearer` in lowercase | Check `$OHIA_TOKEN` is set; the header is exactly `Authorization: Bearer <token>` |
| `415` | Wrong `Content-Type` | Send `application/fhir+json` |
| `422` | Not a transaction Bundle | The body must be `"resourceType":"Bundle"`, `"type":"transaction"`, with entries |
| `502` | HAPI refused the Bundle (for example an invalid resource) | Read the `OperationOutcome` `diagnostics` and fix that resource |
| Receipt stays `pending` for minutes | Your ARex server is slow or not answering; each call can wait up to a minute | Wait, then read the findings. The referral is already stored |
| `HOST_NOT_FOUND` | Your ARex host name does not resolve | Use a real public name |
| `TOKEN_REFUSED` | Your authorization server rejected the token request | Section 4 is almost always the cause: register this server's client id and key |
| `MANIFEST_NOT_CURRENT` | Your published manifest is not `current` | Fix its status; the pull stopped |
| `DIGEST_MISMATCH` / `SIZE_MISMATCH` | The file you serve is not the one the manifest describes | Fix the manifest or the file |

## 8. Not done

- No manifest signature verification, and no resume of an interrupted download.
- Only interaction 1 is handled.
- DNS rebinding between the address check and the connection is not closed.
- The ARex statement numbers cited here (arex-8, 22, 39, 43, 48, 59) were read from a summary of the draft; re-read them against the specification.

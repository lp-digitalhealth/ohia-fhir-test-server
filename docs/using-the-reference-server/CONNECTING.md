# Connecting to the OHIA FHIR test server

This is the quick start for connectathon participants and integrators. By the end you will have the server's address and token, set them once in your terminal, and made your first read and write against it. Then it points you to the right guide for what you are doing next.

## 1. What the server is

A **test server** for the Oral Health Interoperability Alliance (OHIA) connectathon. It holds **synthetic test data only**: never send real patient data.

It is one address with several parts behind it:

| Part | What it is | Detail |
|---|---|---|
| FHIR store (`/fhir`) | A HAPI FHIR R4 server you can read from and write to | [API_REFERENCE.md, section 1](API_REFERENCE.md#1-fhir-store-fhir) |
| Referral receiver (`/ode/receive/...`, `/hie/connie/fhir`) | You send a referral; the server stores it and collects its images from you | [UC04A_SENDING_GUIDE.md](UC04A_SENDING_GUIDE.md) |
| Referral sender | The organizer makes the server send a referral to your system; you fetch its images | [AREX_RETRIEVAL_GUIDE.md](AREX_RETRIEVAL_GUIDE.md) |
| Image server (`/arex`) | Serves a sent referral's images to the receiver who is registered for them (ARex, a draft spec) | [AREX_RETRIEVAL_GUIDE.md](AREX_RETRIEVAL_GUIDE.md) |
| Payer stub (`/cds-services`, `/payer/fhir`) | Prior authorization with CRD (CDS Hooks), DTR (Questionnaire) and PAS (`Claim/$submit`); fixed answers | [API_REFERENCE.md, section 5](API_REFERENCE.md#5-payer-stub-prior-authorization) |
| Provider Access (`/provider-access/fhir`) | The plan's record of one practice's attributed members, read-only | [API_REFERENCE.md, section 6](API_REFERENCE.md#6-provider-access-provider-accessfhir) |
| Patient access (`/patient-access/fhir`) | The payer's CARIN Blue Button view of the test member, read-only | [API_REFERENCE.md, section 7](API_REFERENCE.md#7-patient-access-patient-accessfhir) |
| Patient data (`/patient-data/fhir`) | Two synthetic US Core 6.1.0 patient charts (Joe Castle, Sarah Okonkwo), read-only; no SMART yet | [API_REFERENCE.md, section 7a](API_REFERENCE.md#7a-patient-data-patient-datafhir) |

**Not built yet:** OAuth or SMART login for `/fhir` and the read-only bases (one shared bearer token is used instead), ODE profile validation feedback, ARex manifest signature verification, CDS Hooks JWT checking, and denials or pends from the payer stub. Where a feature is a draft or a stand-in, its guide says so.

**What has been tested:** the server's own automated tests, and the [ohia-facade-tester](https://github.com/lp-digitalhealth/ohia-facade-tester) cases against it. See that repository for what each case covers. An independent partner implementation of the ARex flow has not been confirmed against it.

## 2. What you need from the organizer

The organizer is the person running the server. Ask for:

1. **The server address**, for example `https://<server-host>`.
2. **The access token**: one long secret shared with testers.

Treat the token like a password. Do not post it in chat, mailing lists, issues or screenshots, and do not commit it. If you think it leaked, tell the organizer; it can be replaced. If something here does not work and the troubleshooting table at the end does not help, contact the organizer who gave you the token.

## 3. Authentication

Send this header on **every request** except the open discovery routes:

```
Authorization: Bearer <your-token>
```

- Write `Bearer` with a capital `B`. Lowercase is refused.
- Use **HTTPS** only.
- A missing or wrong token gets `401 Unauthorized`.
- These need **no** token: `GET /fhir/metadata`, the capability statements of the other bases, `GET /cds-services`, and the ARex discovery and key routes. Everything else does.
- ARex image routes (`/arex/List`, `/arex/Binary`) use their own short-lived tokens, not this one. That is covered in the [ARex guide](AREX_RETRIEVAL_GUIDE.md).

The full list of routes and which credential each needs is in [API_REFERENCE.md](API_REFERENCE.md).

## 4. Set your address and token once

Every command below reads two variables, `OHIA_BASE` and `OHIA_TOKEN`. **Replace the text in angle brackets, including the brackets, with your own values.** If you paste the angle-bracket placeholders as they are, the commands fail.

**macOS, Linux, Git Bash, WSL:**

```bash
export OHIA_BASE="https://<server-host>"       # the server root: no /fhir at the end
export OHIA_TOKEN="<your-token>"
```

**Windows PowerShell:**

```powershell
$env:OHIA_BASE  = "https://<server-host>"      # the server root: no /fhir at the end
$env:OHIA_TOKEN = "<your-token>"
$h = @{ Authorization = "Bearer $env:OHIA_TOKEN"; Accept = "application/fhir+json" }
```

Setting them once per terminal session keeps the token out of every command and out of your history. To check that they are set: `echo "$OHIA_BASE"` (bash) or `echo $env:OHIA_BASE` (PowerShell).

## 5. First calls

**curl:**

```bash
# 1. Is it up? No token needed. Expect JSON containing "fhirVersion": "4.0.1".
curl -s "$OHIA_BASE/fhir/metadata" | head -c 300

# 2. Authenticated read. Expect a Bundle, not a 401.
curl -s -H "Authorization: Bearer $OHIA_TOKEN" -H "Accept: application/fhir+json" \
  "$OHIA_BASE/fhir/Patient?_count=5"

# 3. Create a resource. Expect 201 and the new resource.
curl -s -X POST -H "Authorization: Bearer $OHIA_TOKEN" -H "Content-Type: application/fhir+json" \
  -d '{"resourceType":"Patient","name":[{"family":"Example","given":["Test"]}]}' \
  "$OHIA_BASE/fhir/Patient"
```

**PowerShell** (after the variables and `$h` from step 4):

```powershell
Invoke-RestMethod "$env:OHIA_BASE/fhir/metadata" | Select-Object fhirVersion        # no token needed
Invoke-RestMethod "$env:OHIA_BASE/fhir/Patient?_count=5" -Headers $h                 # authenticated read
Invoke-RestMethod -Method Post -Uri "$env:OHIA_BASE/fhir/Patient" -Headers $h -ContentType "application/fhir+json" `
  -Body '{"resourceType":"Patient","name":[{"family":"Example","given":["Test"]}]}'
```

**Postman and similar tools:** set a variable for the server address, choose Authorization type **Bearer Token** and paste the token. Add `Accept: application/fhir+json`. For writes add `Content-Type: application/fhir+json`.

**FHIR client libraries:** configure a bearer-token (or custom `Authorization`) header on the client, with the base URL `<server-host>/fhir`. `/fhir` has no OAuth token endpoint, so do not configure one there.

`GET /fhir/metadata` is a draft statement of the capability this test server is going for; its `rest.documentation` says which parts are implemented today and which are only the target.

## 6. Where to go next

| You want to | Read |
|---|---|
| Read and write FHIR resources, search the oral EOBs | [API_REFERENCE.md, sections 1 and 7](API_REFERENCE.md) |
| Send a referral with images to this server | [UC04A_SENDING_GUIDE.md](UC04A_SENDING_GUIDE.md) |
| Receive a referral from this server and fetch its images | The next section, then [AREX_RETRIEVAL_GUIDE.md](AREX_RETRIEVAL_GUIDE.md) |
| Send a UC03 referral through the HIE seat | [API_REFERENCE.md, section 2](API_REFERENCE.md#2-receiving-referrals-from-you) |
| Try prior authorization, provider access or patient access | [API_REFERENCE.md, sections 5 to 7](API_REFERENCE.md) |
| Run the automated tester | [README.md](README.md) of this folder |

## 7. Receiving a referral from this server and fetching its images

In UC07 **this server plays the referring practice** and **you play the receiving practice**. The organizer triggers a send to your FHIR endpoint, and you then fetch the referral's radiographs from this server with ARex. ARex is a **draft** specification (v0.2.0).

### Register once with the organizer

Send the organizer these four things (never your private key):

1. A **client id** you choose (letters, digits, `.`, `_`, `-`).
2. The organization you play. For UC07 that is `Organization/org-restorative-dental-tx`.
3. Your **FHIR base URL**: `https://` and publicly reachable. The server sends only to URLs you registered, and refuses private or local addresses.
4. Your **public key as a JWK**: RSA of 2048 bits or more (signs with RS384) or EC P-384 (signs with ES384). A quick way to make an RSA pair in Python (needs `pip install cryptography`):

```python
import base64
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives import serialization
key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
b64 = lambda i: base64.urlsafe_b64encode(i.to_bytes((i.bit_length() + 7) // 8, "big")).rstrip(b"=").decode()
n = key.public_key().public_numbers()
print({"kty": "RSA", "kid": "my-key-1", "alg": "RS384", "use": "sig", "n": b64(n.n), "e": b64(n.e)})   # send this
open("my-private-key.pem", "wb").write(key.private_bytes(serialization.Encoding.PEM,
    serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))                                 # keep this secret
```

If your endpoint needs a bearer token, give it to the organizer; it is used for that one send and is not stored or logged.

### What your endpoint receives

When the organizer sends, your endpoint gets **one** request: `POST <your FHIR base URL>` with `Content-Type: application/fhir+json`. The body is a FHIR `Bundle` of type `transaction`, each entry a `PUT` of one resource: the referral `ServiceRequest` and coordination `Task`, the patient, practitioners and organizations, clinical notes and imaging pointers, a payer-notification `Communication`, and the ARex manifest (a `List`) with one `DocumentReference` per image.

- **Answer with a `2xx`** to accept. To refuse, return an `OperationOutcome` with the reason; the organizer sees your status code and the start of your response. The server waits up to 60 seconds.
- **Every send is a new referral**: a new referral id (`REF-2026-UC07-001-<send id>`) and new ids for the referral, task and ARex resources. The patient, practitioners and organizations keep the same ids each time.
- **The DICOM address in each `ImagingStudy` is a placeholder.** This server does not serve DICOM yet. Fetch the radiographs with [ARex](AREX_RETRIEVAL_GUIDE.md).
- The Bundle's shape is the server's reading of the draft ODE guide, which has no UC07 page. If your system expects something different, tell the organizer.
- The radiographs in the manifest are sample images (watermarked "SAMPLE", about 285 KB each), not the patient's. The manifest signature in the data is a placeholder.

Save the request body to a file (for example `received-bundle.json`). Then follow the [ARex retrieval guide](AREX_RETRIEVAL_GUIDE.md): it has a ready script and a step-by-step curl version.

## 8. Good to know

- **The server is shared.** Everyone with the token can read and change everyone's data. Give your resources an identifier or tag that identifies you, and do not rely on another tester's data staying unchanged.
- **Responses follow FHIR.** Errors come back as an `OperationOutcome`. A `401` comes from the access check, before FHIR is involved.
- **Browsers:** CORS preflight requests (`OPTIONS`) are let through without a token, but the real request still needs it. A web page that holds the token exposes it to its visitors, so do not ship the token in a page.
- **This access method is interim.** A proper OAuth login is planned, and you will be told before it changes.
- **If something looks wrong:** report the time, the request (without the token), the status code and the response body to the organizer who gave you the token.

## 9. Troubleshooting

| You see | Likely cause | What to do |
|---|---|---|
| `401` on every call | Token missing, mistyped, or `bearer` in lowercase | Check `echo "$OHIA_TOKEN"` is not empty (it should be set, not the literal `<your-token>`); header is exactly `Authorization: Bearer <token>` |
| curl reports a malformed URL or an unknown host, or every path is `404` | `OHIA_BASE` is empty, still the placeholder, or ends with `/fhir` | Re-run the variable step in section 4; the base is the server root |
| `401` only on some paths | You sent the shared token to `/arex/List` or `/arex/Binary` | Those need an ARex token; see the ARex guide |
| `curl` cannot verify the certificate, or cannot connect | Wrong host, a proxy rewriting TLS, or the server is down | Check the address with the organizer; do not turn off certificate checking |
| `502` on an `/ode/receive` or `/hie` route | HAPI or a downstream party refused or was unreachable | Read the `OperationOutcome` `diagnostics`; see the UC04a guide |
| `502` or `503` on `/ode/...`, `/arex/...`, `/payer/...` but `/fhir` works | The facade part of the server is down | Tell the organizer; `/fhir` is deliberately independent |
| Search returns "not loaded yet" | The organizer has not loaded that data | Ask the organizer |
| Everything worked yesterday, now data differs | Another tester changed shared data | Use your own identifiers; re-create what you need |

## Not verified

- Browser CORS behaviour has not been tested end to end.
- The shapes above describe the server's code and capability statements; they have not been re-run against every client library.

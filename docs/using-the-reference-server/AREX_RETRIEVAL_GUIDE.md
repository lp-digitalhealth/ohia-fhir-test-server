# Fetching a referral's images with ARex

For testers who **receive** a referral from the OHIA test server (UC07: you play the receiving practice). The referral does not carry the radiographs inside it. It carries a **manifest** (an ARex `List`) that points to each image by URL. You fetch the images yourself, with a short-lived token, and check each one against the SHA-256 digest the manifest publishes.

At the end you will have the images on disk, each verified against its digest, and you will know what to do when a step fails.

In UC07, a practice first retrieves the original DICOM image with SMART Imaging Access, and uses ARex if that is not possible. This server does not serve DICOM yet, and the DICOM addresses in the data are placeholders. Use ARex here.

ARex is a **draft** specification (v0.2.0). Where the draft is silent, this server makes a choice and says so below.

**What has been tested:** the script and every command in this guide were run against the facade in this repository, running beside a real HAPI server, with a stand-in receiver. Not tested: any receiver other than that stand-in, and a deployment other than the organizer's.

## 1. What you need before you start

1. **Registered with the organizer** (once): a client id, the organization you play (`Organization/org-restorative-dental-tx` for UC07), your FHIR base URL and your **public** key. How: [CONNECTING.md, "Register once with the organizer"](CONNECTING.md#register-once-with-the-organizer). Your private key never leaves your machine.
2. **The referral Bundle your endpoint received.** Save the request body to a file, for example `received-bundle.json`. It contains the manifest and the list of images.
3. **Python 3 with `PyJWT` and `cryptography`** for the script: `pip install PyJWT cryptography`. Any language with a JOSE library works; see "Other languages".
4. **The server address** in a variable, so the commands below work as written. Replace the text in angle brackets, including the brackets:

```bash
export OHIA_BASE="https://<server-host>"       # the server root: no /fhir at the end
```

PowerShell: `$env:OHIA_BASE = "https://<server-host>"`.

## 2. The flow in six steps

| # | Step | Request |
|---|---|---|
| 1 | Read the manifest id and the image URLs out of the Bundle | (local) |
| 2 | Discover the token endpoint | `GET $OHIA_BASE/arex/.well-known/smart-configuration` |
| 3 | Sign a client assertion with your private key | (local) |
| 4 | Ask for a token for this one manifest | `POST <token endpoint>` |
| 5 | Download each image with the token | `GET <image url>` with `Authorization: Bearer <token>` |
| 6 | Check each image against its published SHA-256 and size | (local) |

The script takes the server address from the image URLs in the Bundle; pass `--base` to override it.

## 3. Option A: run the script

The script is [`examples/arex_fetch.py`](examples/arex_fetch.py) in this folder. It is the single maintained copy; this guide does not duplicate it. Download or copy that file, then:

```bash
pip install PyJWT cryptography
python arex_fetch.py --bundle received-bundle.json --client-id my-client \
       --key my-private-key.pem --kid my-key-1 --out downloads
```

| Option | Meaning |
|---|---|
| `--bundle` | The referral Bundle your endpoint received (required) |
| `--client-id` | The client id you registered (required) |
| `--key` | Your **private** key, PEM (required) |
| `--kid` | The key id of the public JWK you registered |
| `--alg` | `RS384` (default) or `ES384` for an EC P-384 key |
| `--base` | Server root, if you do not want it taken from the image URLs |
| `--out` | Output folder (default `downloads`) |

You should see one `OK` line per image and exit code 0:

```
manifest arex-manifest-radiographs-<send id>, 2 content object(s), token endpoint https://<server-host>/arex/auth/token
OK   arex-entry-bitewing-<send id> -> downloads/arex-entry-bitewing-<send id>.png (<n> bytes, sha-256 verified)
OK   arex-entry-periapical-<send id> -> downloads/arex-entry-periapical-<send id>.png (<n> bytes, sha-256 verified)
```

What the script does for you, and what it refuses to do:

- It never saves an image whose digest or size does not match. It prints `FAIL ... Not saved.` and exits 1; the other images are still processed.
- Tokens last 5 minutes. If one runs out mid-download (HTTP 401), it gets a new token **once** and carries on.
- It never turns off TLS verification.

| Exit code | Meaning |
|---|---|
| 0 | every image fetched and verified |
| 1 | at least one image failed its check or could not be fetched (or the Bundle was not usable) |
| 2 | no token was issued (the message says why) |

## 4. Option B: by hand with curl


This is the same flow, one step at a time, so you can see exactly what goes over the wire. It needs `curl`, `python3` with `PyJWT` and `cryptography`, and a bash shell (Linux, macOS, Git Bash or WSL). Run it from the folder that holds `received-bundle.json` and `my-private-key.pem`, with `OHIA_BASE` set as above. It does not use the shared token: ARex has its own.

```bash
set -e
BASE="${OHIA_BASE:?set OHIA_BASE first (see the variable step above)}"   # the server root, no /fhir
CLIENT=my-client; KID=my-key-1; BUNDLE=received-bundle.json

# 0. what is in the Bundle you received: the manifest id, and each image's URL, declared digest and size
read -r MANIFEST < <(python3 -c 'import json,sys; b=json.load(open(sys.argv[1])); print(next(e["resource"]["id"] for e in b["entry"] if e["resource"]["resourceType"]=="List" and any(p.endswith("arex-manifest") for p in e["resource"].get("meta", {}).get("profile", []))))' $BUNDLE)
python3 - $BUNDLE > objects.tsv <<'EOF'
import json, sys
b = json.load(open(sys.argv[1]))
for e in b["entry"]:
    r = e["resource"]
    if r["resourceType"] == "DocumentReference" and any(p.endswith("arex-content-entry") for p in r.get("meta", {}).get("profile", [])):
        a = r["content"][0]["attachment"]
        digest = next(x["valueString"] for ext in a["extension"] if ext["url"].endswith("arex-digest") for x in ext["extension"] if x["url"] == "value")
        print("\t".join([r["id"], a["url"], digest, str(a["size"]), a["contentType"]]))
EOF
echo "manifest: $MANIFEST"; cat objects.tsv | cut -c1-110

# 1. discovery
TOKEN_URL=$(curl -s $BASE/arex/.well-known/smart-configuration | python3 -c 'import sys,json; print(json.load(sys.stdin)["token_endpoint"])')
echo "token endpoint: $TOKEN_URL"

# 2. sign a client assertion (valid 2 minutes, usable once)
ASSERTION=$(TOKEN_URL=$TOKEN_URL CLIENT=$CLIENT KID=$KID python3 - <<'EOF'
import os, time, uuid, jwt
now = int(time.time())
print(jwt.encode({"iss": os.environ["CLIENT"], "sub": os.environ["CLIENT"], "aud": os.environ["TOKEN_URL"],
                  "iat": now, "exp": now + 120, "jti": str(uuid.uuid4())},
                 open("my-private-key.pem", "rb").read(), algorithm="RS384", headers={"kid": os.environ["KID"]}))
EOF
)

# 3. ask for a token for this one manifest
ACCESS=$(curl -s -X POST "$TOKEN_URL" \
  --data-urlencode grant_type=client_credentials \
  --data-urlencode client_assertion_type=urn:ietf:params:oauth:client-assertion-type:jwt-bearer \
  --data-urlencode "client_assertion=$ASSERTION" \
  --data-urlencode "authorization_details=[{\"type\":\"arex-manifest\",\"manifest\":\"$MANIFEST\"}]" \
  | python3 -c 'import sys,json; print(json.load(sys.stdin)["access_token"])')
echo "got a token: ${#ACCESS} characters"

# 4. read the manifest
curl -s -H "Authorization: Bearer $ACCESS" $BASE/arex/List/$MANIFEST | python3 -c 'import sys,json; m=json.load(sys.stdin); print("manifest status:", m["status"], "| entries:", len(m["entry"]))'

# 5 + 6. fetch each image and verify it
mkdir -p by-hand
while IFS=$'\t' read -r ID URL DIGEST SIZE TYPE; do
  curl -s -H "Authorization: Bearer $ACCESS" -H "Accept: $TYPE" -o "by-hand/$ID.png" "$URL"
  GOT=$(sha256sum "by-hand/$ID.png" | cut -d' ' -f1); LEN=$(stat -c%s "by-hand/$ID.png")
  if [ "$GOT" = "$DIGEST" ] && [ "$LEN" = "$SIZE" ]; then echo "OK   $ID ($LEN bytes, digest matches)"; else echo "FAIL $ID"; fi
done < objects.tsv
```

### What each step returns

**Discovery** (`GET /arex/.well-known/smart-configuration`, no token needed):

```json
{
  "issuer": "https://<server-host>/arex",
  "token_endpoint": "https://<server-host>/arex/auth/token",
  "grant_types_supported": ["client_credentials"],
  "token_endpoint_auth_methods_supported": ["private_key_jwt"],
  "token_endpoint_auth_signing_alg_values_supported": ["RS384", "ES384"],
  "scopes_supported": ["system/Binary.r", "system/List.rs"],
  "authorization_details_types_supported": ["arex-manifest"]
}
```

**Token** (`POST` to the token endpoint, form-encoded): `200` with `access_token`, `token_type: "bearer"`, `expires_in: 300`, `scope`, and an echo of your `authorization_details`. The response is marked `Cache-Control: no-store`.

**Manifest** (`GET /arex/List/<manifest id>`): the `List` as it was in your Bundle, with `status: current`.

**Image** (`GET` the entry's `content.attachment.url`): the raw bytes with the image's content type. Send `Accept: application/fhir+json` to get a FHIR `Binary` with base64 `data` instead. You can also ask for part of a file: `Range: bytes=0-9` returns `206` with a `Content-Range` header.

**Find the manifest by the referral id** (optional): `GET /arex/List?arex-manifest-transaction-identifier=urn:ohia:referral-id|<referral id>` returns a search `Bundle` with your manifest, only if your token is for it.

## 5. The rules to know

- **Anonymous access is never allowed.** Every manifest and image request needs a token. The shared bearer token of the rest of the server does **not** work here.
- **A token opens exactly one manifest** and that manifest's images, nothing else. Ask for a second manifest and you need a second token.
- **A token lasts 300 seconds (5 minutes).** Get a new one when it runs out; that needs a new client assertion. A server restart also invalidates tokens.
- **A client assertion works once.** Its `jti` is remembered, so you cannot send the same one twice. Make a new one for every token request. Its `exp` must be in the future and at most 5 minutes ahead.
- **The manifest stays retrievable for 30 days** from the moment it was sent (the `arex-expires` value in the manifest; 30 days is the server's default). After that, retrieval is refused even with a brand-new token. The organizer can also retract it earlier.
- **Scopes:** only `system/List.rs` and `system/Binary.r` are offered; leaving `scope` out grants both.
- **Always verify the digest.** Do not use an image whose SHA-256 or size does not match what the manifest declares.
- **The images are samples.** The UC07 radiographs are real sample radiographs watermarked "SAMPLE" (about 285 KB each); they do not show the patient's tooth or diagnosis. The manifest signature in the data is a placeholder, and this server does not verify manifest signatures.

## 6. When something goes wrong

| You see | What it means | What to do |
|---|---|---|
| Token request: `401 invalid_client` | Your assertion was refused. The answer is the same for every cause on purpose. Common causes: you signed with a different key than the one you registered, the `kid` does not match, wrong algorithm (only RS384 or ES384), an RSA key under 2048 bits, `aud` is not the token URL exactly, `exp` is more than 5 minutes ahead or already past, or you reused a `jti`. | Check each of those; make a fresh assertion. |
| Token request: `400 invalid_grant` | That manifest is not available to you: it does not exist, was meant for another tester or another organization, has expired, or was retracted. These look identical on purpose. | Check the manifest id in your Bundle. Ask the organizer to confirm your registration and to send again. |
| Token request: `400 invalid_request` | `authorization_details` is missing, or is not exactly one `{"type":"arex-manifest","manifest":"<id>"}` entry. | Fix the request. |
| Token request: `400 invalid_scope` | Only `system/List.rs` and `system/Binary.r` are offered. | Drop or correct `scope`. |
| Token request: `400 unsupported_grant_type` | `grant_type` is not `client_credentials`. | Fix it. |
| Token request: `415` | The body is not `application/x-www-form-urlencoded`. | Send a form, not JSON. |
| Manifest or image: `401` | No token, a bad token, or the 5-minute token ran out. | Get a new token. |
| Manifest or image: `404` | Not found **or not yours**, expired, or retracted. By design it never says which. | Check you are using the token for this manifest, and that the 30 days have not passed. |
| Image: `416` | The `Range` header is not valid for this file. | Fix or drop it. |
| Image: `500` | The server's stored copy failed its own integrity check, so it was not served. | Tell the organizer. |
| `FAIL ... digest or size mismatch` | The bytes you got differ from what the manifest declares. | Do not use the file. Tell the organizer. |
| `Discovery failed` or a connection error | Wrong `OHIA_BASE` (for example with `/fhir` on the end) or the server is down. | Check the variable; ask the organizer. |

## 7. Other languages

Any JOSE library can do step 3. The assertion is a JWT with:

| Part | Value |
|---|---|
| Header `alg` | `RS384` (RSA key of 2048 bits or more) or `ES384` (EC P-384) |
| Header `kid` | the key id of your registered public key (recommended) |
| `iss` and `sub` | your client id (both the same) |
| `aud` | the `token_endpoint` from discovery, exactly |
| `iat` | now |
| `exp` | now + at most 300 seconds |
| `jti` | a new unique value every time |

The token request is a form `POST` with these fields: `grant_type=client_credentials`, `client_assertion_type=urn:ietf:params:oauth:client-assertion-type:jwt-bearer`, `client_assertion=<the JWT>`, `authorization_details=[{"type":"arex-manifest","manifest":"<manifest id>"}]`, and optionally `scope=system/List.rs system/Binary.r`.

Only the Python script and the curl version above were run. Another language is yours to verify.

## 8. Safety notes

- Never send your **private** key to anyone, and never paste it, or an access token, into chat, tickets or logs.
- Do not disable TLS certificate checks to "make it work".
- The `arex-manifest` value in `authorization_details` is this server's own choice, because the draft specification does not name a type. If your client library needs a different value, tell the organizer.

## Not verified

- ARex wording was read from the draft specification (v0.2.0) through a summary; the assertion, scope and `authorization_details` rules above describe what this server's code does, not necessarily what the final specification will require.
- Behaviour on a deployment with a different manifest lifetime: 30 days is the default; the `arex-expires` value in your manifest is authoritative.

For every route and error across the server, see [API_REFERENCE.md](API_REFERENCE.md).

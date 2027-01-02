#!/usr/bin/env python3
"""Does the 360X bridge store what it takes on the FHIR server? Needs deploy/.env in the environment.

  bridge_check.py send              sends UC08's published referral three times, as a 360X package, as a C-CDA alone and as an HL7 v2 message
                                    alone, each under a new number, and reads it back from the FHIR server. A new number: one that the bridge knows proves nothing.
  bridge_check.py stored < answer   reads back the referral of an answer of the bridge, or of a push that the page made.
                                    Exit code 3: the bridge refused, because the referral with this number is already under way.
  bridge_check.py answer            sends a C-CDA alone, accepts it as the dentist, and collects the 360X answer as the practice.
  bridge_check.py collected <number> [<address of the bridge>]    only the last step.
"""
import base64
import hashlib
import io
import json
import os
import secrets
import sys
import urllib.error
import urllib.request
import zipfile
from pathlib import Path

NUMBER = b"REF-2027-008"
SENT = Path(__file__).resolve().parent.parent / "facade/src/test/resources/uc08-kidney/01-request-coded"


def ask(path, token, body=None, kind="application/fhir+json", base=None):
    """(status, JSON or None, text)"""
    request = urllib.request.Request((base or os.environ["PUBLIC_BASE_URL"]).rstrip("/") + path, data=body,
                                     headers={"Authorization": "Bearer " + os.environ[token], "Content-Type": kind, "Cache-Control": "no-cache"})
    try:
        with urllib.request.urlopen(request, timeout=120) as answer:
            status, text = answer.status, answer.read()
    except urllib.error.HTTPError as e:
        status, text = e.code, e.read()
    except OSError as e:
        sys.exit(f"FAIL no answer from {path}: {e}")
    text = text.decode("utf-8", "replace")
    return status, parsed(text), text


def parsed(text):
    try:
        found = json.loads(text)
    except ValueError:
        return None
    return found if isinstance(found, dict) else None


def package(number):
    """The published package under another number of the same length, with the hashes in its index made right again."""
    with zipfile.ZipFile(SENT / "package.zip") as z:
        files = {n: z.read(n) for n in z.namelist()}
    new = {n: d.replace(NUMBER, number) for n, d in files.items()}
    index = next(n for n in files if n.endswith("METADATA.XML"))
    for n in files:
        if n != index:
            new[index] = new[index].replace(hashlib.sha1(files[n]).hexdigest().encode(), hashlib.sha1(new[n]).hexdigest().encode())
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w") as z:
        for n, d in new.items():
            z.writestr(n, d)
    return out.getvalue()


def stored(said, what):
    number, task = said.get("referral_id"), str(said.get("task_id") or "").split("/")[-1]
    if not number or not task:
        sys.exit(f"FAIL the bridge names no Task for {what}: {json.dumps(said)[:400]}")
    found = {}
    for kind, path in (("Task", lambda: f"Task/{task}"), ("ServiceRequest", lambda: found["Task"]["focus"]["reference"]),
                       ("Patient", lambda: found["ServiceRequest"]["subject"]["reference"])):
        try:
            where = path()
        except KeyError as e:
            sys.exit(f"FAIL {number} is not whole on the FHIR server: no {e} before the {kind}")
        status, found[kind], text = ask("/fhir/" + where, "API_TOKEN")
        if status != 200 or not found[kind]:
            sys.exit(f"FAIL {number} is not whole on the FHIR server: {where} answers {status} {text[:200]}")
    if number not in [i.get("value") for i in found["Task"].get("identifier", [])]:
        sys.exit(f"FAIL Task/{task} is not of {number}")
    print(f"PASS {what}: the bridge stored {number} on the FHIR server, Task/{task}")


def send():
    for what, kind, make in (("a 360X package", "application/zip", package),
                             ("a C-CDA alone", "application/xml", lambda n: (SENT / "document.xml").read_bytes().replace(NUMBER, n)),
                             ("an HL7 v2 message alone", "application/hl7-v2", lambda n: (SENT / "message.hl7").read_bytes().replace(NUMBER, n))):
        number = "REF-" + secrets.token_hex(4).upper()
        status, said, text = ask("/360x/inbound", "BRIDGE_TOKEN", make(number.encode()), kind)
        if status != 200 or not said:
            sys.exit(f"FAIL the bridge answers {status} to {what}: {text[:600]}")
        if said.get("referral_id") != number or said.get("action") == "already_received":
            sys.exit(f"FAIL the bridge did not store {what} as new: {text[:400]}")
        stored(said, what)


def collected(number, base=None):
    """The practice finds one answer, a 360X package in which the dentist accepts this referral."""
    status, said, text = ask(f"/360x/outbox/{number}", "BRIDGE_TOKEN", base=base)
    if status != 200 or not said:
        sys.exit(f"FAIL the answers for {number} can not be collected: {status} {text[:300]}")
    found = [m for m in said.get("messages", []) if m.get("event") == "accept"]
    if len(found) != 1:
        sys.exit(f"FAIL {len(found)} acceptances wait for {number}, not one")
    with zipfile.ZipFile(io.BytesIO(base64.b64decode(found[0]["package"]["content"]))) as z:
        order = next((z.read(n).decode() for n in z.namelist() if n.endswith(".HL7")), "")
    if not order.startswith("MSH|") or number not in order:
        sys.exit(f"FAIL the answer has no HL7 v2 message about {number}")
    print(f"PASS the practice collected the dentist's answer to {number}: accepted")


def answer():
    number = "REF-" + secrets.token_hex(4).upper()
    status, said, text = ask("/360x/inbound", "BRIDGE_TOKEN", (SENT / "document.xml").read_bytes().replace(NUMBER, number.encode()), "application/xml")
    task = str((said or {}).get("task_id") or "").split("/")[-1]
    if status != 200 or not task:
        sys.exit(f"FAIL the bridge answers {status} to a C-CDA alone: {text[:400]}")
    status, listed, text = ask("/ode/bridge/referrals", "API_TOKEN")
    row = next((r for r in (listed or {}).get("referrals", []) if r["number"] == number), None)
    if not row or not row["canAccept"] or "Brooks" not in row["patient"]:
        sys.exit(f"FAIL the dentist does not see {number}: {status} {row or text[:400]}")
    status, opened, text = ask(f"/ode/bridge/referrals/{task}", "API_TOKEN")
    kinds = {e["resource"]["resourceType"] for e in (opened or {}).get("bundle", {}).get("entry", [])}
    if not {"Patient", "ServiceRequest", "Condition", "MedicationRequest", "AllergyIntolerance"} <= kinds:
        sys.exit(f"FAIL {number} does not open whole: {status} {sorted(kinds) or text[:400]}")
    status, _, text = ask(f"/ode/bridge/referrals/{task}/accept", "API_TOKEN", b"")
    if status != 200:
        sys.exit(f"FAIL the dentist can not accept {number}: {status} {text[:400]}")
    _, now, text = ask(f"/fhir/Task/{task}", "API_TOKEN")
    if (now or {}).get("status") != "accepted" or now.get("businessStatus", {}).get("text") != "Accepted":
        sys.exit(f"FAIL Task/{task} is not accepted on the FHIR server: {text[:400]}")
    print(f"PASS the dentist accepted {number}: Task/{task}")
    if ask(f"/ode/bridge/referrals/{task}/accept", "API_TOKEN", b"")[0] != 409:
        sys.exit("FAIL a referral can be accepted twice")
    collected(number)


def from_answer(text):
    said = parsed(text)
    if said is None:
        sys.exit(f"FAIL this is no answer of the bridge: {text[:400] or 'nothing came'}")
    answer = said["answer"] if isinstance(said.get("answer"), dict) else said
    if said.get("outcome", "delivered") != "delivered":
        why = str(answer.get("detail") or said.get("error") or said)[:400]
        print(f"The bridge did not take it: {why}")
        sys.exit(3 if "already under way" in why else 1)
    stored(answer, "a push from the page" if answer is not said else "the referral")


if __name__ == "__main__":
    if sys.argv[1:] == ["send"]:
        send()
    elif sys.argv[1:] == ["answer"]:
        answer()
    elif sys.argv[1:2] == ["collected"] and len(sys.argv) in (3, 4):
        collected(*sys.argv[2:])
    elif sys.argv[1:] == ["stored"]:
        from_answer(sys.stdin.read())
    else:
        sys.exit(__doc__)

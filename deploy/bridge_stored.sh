#!/usr/bin/env bash
# Is the referral that the bridge took on the FHIR server? Reads the bridge's answer from standard input, or the record of
# the push that the page keeps. Needs PUBLIC_BASE_URL and API_TOKEN (deploy/.env).
set -euo pipefail
python3 -c '
import json, os, sys, urllib.request
said = json.load(sys.stdin)
said = said["answer"] if isinstance(said.get("answer"), dict) else said
number, task = said.get("referral_id"), str(said.get("task_id") or "").removeprefix("Task/")
if not number or not task:
    sys.exit("FAIL the bridge names no Task: " + str(said)[:400])
def get(path):
    ask = urllib.request.Request(os.environ["PUBLIC_BASE_URL"] + "/fhir/" + path, headers={"Authorization": "Bearer " + os.environ["API_TOKEN"]})
    return json.load(urllib.request.urlopen(ask, timeout=60))
try:
    found = get("Task/" + task)
    request = get(found["focus"]["reference"])
    patient = get(request["subject"]["reference"])
except (OSError, KeyError, ValueError) as e:
    sys.exit(f"FAIL the referral {number} is not whole on the FHIR server: {type(e).__name__} {e}")
if number not in [i.get("value") for i in found.get("identifier", [])]:
    sys.exit(f"FAIL Task/{task} is not of {number}")
print(f"PASS the bridge stored {number} on the FHIR server: Task/{task}, for " + patient["name"][0]["family"])
'

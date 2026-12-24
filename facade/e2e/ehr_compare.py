"""Is the FHIR file of the pushed referral the same as the one from the reference package? Used by ehr_e2e.sh.

Allowed differences: ids made for one message, what follows from them (the note's size and hash), and the time at which
the bridge did the conversion (Provenance.recorded)."""
import base64, difflib, json, re, sys


def plain(text):
    text = re.sub(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", "UUID", text)
    return re.sub(r"\b2\.25\.\d+", "UUID-OID", text)


def walk(value, key=""):
    if isinstance(value, dict):
        return {k: walk(v, k) for k, v in value.items() if k not in ("size", "hash", "recorded")}
    if isinstance(value, list):
        return [walk(v, key) for v in value]
    if isinstance(value, str):
        if key == "data":
            return plain(base64.b64decode(value).decode("utf-8", "replace"))
        return plain(value)
    return value


def read(path):
    with open(path, encoding="utf-8") as f:
        return json.dumps(walk(json.load(f)), indent=1, sort_keys=True).splitlines()


diff = [d for d in difflib.unified_diff(read(sys.argv[2]), read(sys.argv[1]), "reference", "pushed", lineterm="", n=0)]
if diff:
    print("\n".join(d[:400] for d in diff[:60]))
    sys.exit("FAIL the bridge's file for the pushed referral differs from the reference")
print("PASS the bridge's file for the pushed referral is the reference's, apart from ids")

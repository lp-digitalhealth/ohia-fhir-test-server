"""Did every value of ehr_full_record.sql arrive in the bridge's FHIR file? Used by ehr_e2e.sh."""
import json
import sys

entries = json.load(open(sys.argv[1], encoding="utf-8"))["entry"]
by_url = {e["fullUrl"]: e["resource"] for e in entries}
of = lambda kind: [e["resource"] for e in entries if e["resource"]["resourceType"] == kind]
one = lambda kind, words: next((r for r in of(kind) if words in json.dumps(r.get("code") or r.get("medicationCodeableConcept") or r.get("name"))), {})
status = lambda r: (r.get("clinicalStatus") or {}).get("coding", [{}])[0].get("code") or r.get("status")
text = lambda r: json.dumps(r)
NPI = "http://hl7.org/fhir/sid/us-npi"
numbers = lambda r: [i.get("value") for i in r.get("identifier", []) if i.get("system") == NPI]
US = "http://hl7.org/fhir/us/core/StructureDefinition/us-core-"
patient = of("Patient")[0]
extra = {x["url"]: x for x in patient.get("extension", [])}
drug = one("MedicationRequest", "mlodipine")
how = (drug.get("dosageInstruction") or [{}])[0]
prescriber = by_url.get((drug.get("requester") or {}).get("reference"), {})
prescriber = by_url.get((prescriber.get("practitioner") or {}).get("reference"), prescriber)
plans = {c["payor"][0]["reference"]: c for c in of("Coverage")}
plan = {by_url[url]["name"]: c for url, c in plans.items()}
classes = lambda name: {k["type"]["coding"][0]["code"]: (k.get("value"), k.get("name")) for k in plan[name].get("class", [])}
insured = lambda name: by_url.get((plan[name].get("subscriber") or {}).get("reference"), {})
is_to = lambda name: plan[name]["relationship"]["coding"][0]["code"]
penicillin, tape, amoxicillin = (one("AllergyIntolerance", w) for w in ("Penicillin", "Adhesive tape", "moxicillin"))
kidney = one("Organization", "The Kidney and Hypertension Center")

checks = {
    "the practice's own NPI": "2900000219" in numbers(kidney),
    "the clinician's own phone": any("513-555-0177" in text(r.get("telecom", [])) for r in of("PractitionerRole")),
    "race": "2106-3" in text(extra.get(US + "race")),
    "ethnicity": "2186-5" in text(extra.get(US + "ethnicity")),
    "birth sex": extra.get(US + "birthsex", {}).get("valueCode") == "F",
    "group number, and not as a name": classes("Humana").get("group") == ("GRP-77", None),
    "plan number and name": classes("Humana").get("plan") == ("PLN-9", "Humana Medicare Advantage"),
    "the patient is the spouse of the insured person": is_to("Humana") == "spouse" and "Paul" in text(insured("Humana")),
    "the patient is the child of the insured person": is_to("Humana Dental") == "child" and "Ruth" in text(insured("Humana Dental")),
    "the insured person's birth date": insured("Humana Dental").get("birthDate") == "1941-05-06",
    "a resolved problem, with its last day": status(one("Condition", "N18.6")) == "resolved" and one("Condition", "N18.6").get("abatementDateTime") == "2026-11-05",
    "a resolved problem without a last day": status(one("Condition", "I12.0")) == "resolved",
    "an inactive problem": status(one("Condition", "Z99.2")) == "inactive",
    "an active problem": status(one("Condition", "Z79.4")) == "active",
    "dose and unit": "5" in text(how.get("doseAndRate")) and '"mg"' in text(how.get("doseAndRate")),
    "the name of a drug or problem is only its name": (drug.get("medicationCodeableConcept") or {}).get("text") == "Amlodipine" and one("Condition", "N18.6")["code"].get("text") == "End-stage renal disease",
    "directions": how.get("text") == "One tablet every morning",
    "first day of a drug": "2025-03-01" in text(how.get("timing")),
    "prescriber": numbers(prescriber) == ["2100000233"],
    "day of the prescription": drug.get("authoredOn") == "2025-02-27",
    "who wrote the list is not called the prescriber": not any("requester" in m for m in of("MedicationRequest") if m is not drug),
    "a stopped drug": status(one("MedicationRequest", "arvedilol")) == "stopped" and "2026-10-01" in text(one("MedicationRequest", "arvedilol")),
    "a drug on hold": status(one("MedicationRequest", "torvastatin")) == "on-hold",
    "a completed drug": status(one("MedicationRequest", "evelamer")) == "completed",
    "a dose without a unit": '"value": 1' in text(one("MedicationRequest", "inacalcet").get("dosageInstruction")),
    "an allergy with its code": "764146007" in text(penicillin.get("code")) and status(penicillin) == "active",
    "its reaction, coded": "126485001" in text(penicillin.get("reaction")) and "Hives" in text(penicillin.get("reaction")),
    "an inactive allergy in words": status(tape) == "inactive" and "Itching" in text(tape.get("reaction")) and "coding" not in tape.get("code", {}),
    "a resolved allergy, coded in RxNorm": status(amoxicillin) == "resolved" and '"723"' in text(amoxicillin.get("code")),
}
for name, good in checks.items():
    print("PASS" if good else "FAIL", name)
print(f"{sum(checks.values())} of {len(checks)} values arrived")
sys.exit(0 if all(checks.values()) else 1)

package org.ohia.facade.ehr;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntFunction;
import org.ohia.facade.common.BadDataException;

/**
 * Builds the 360X referral request (PCC-55) of a practice that does not use FHIR, from its own tables only: the HL7 v2
 * order (OMG^O19), the C-CDA Referral Note, and the XDM package that holds both.
 *
 * <p>The target is {@code 360x/uc08-kidney/01-request-coded} in ohia-test-data; the tests compare the two. A code is
 * written only where the table has one. Problems, medications and allergies without a code go as the practice's words.
 */
final class ReferralRequest360x {

    /** @param controlId MSH-10; @param packageZip the XDM package, ready to send */
    record Built(String controlId, String hl7v2, String document, byte[] packageZip) {
    }

    private static final String LOINC = "2.16.840.1.113883.6.1";
    private static final String SNOMED = "2.16.840.1.113883.6.96";
    private static final String ICD10 = "2.16.840.1.113883.6.90";
    private static final String RXNORM = "2.16.840.1.113883.6.88";
    private static final String NUCC = "2.16.840.1.113883.6.101";
    static final String NPI = "2.16.840.1.113883.4.6";
    private static final String CDC_RACE = "2.16.840.1.113883.6.238";
    /** HL7 table 0063. The record says who the patient is to the insured person, IN1-17 the other way round. */
    private static final Map<String, String> RELATIONSHIP = Map.of("self", "SEL^Self^HL70063", "spouse", "SPO^Spouse^HL70063", "child", "PAR^Parent^HL70063");
    private static final Map<String, String> INSURED_IS = Map.of("spouse", "spouse", "child", "parent");
    /** C-CDA's status of a drug, by the word in the record. */
    private static final Map<String, String> DRUG_STATUS = Map.of("on-hold", "suspended", "stopped", "aborted", "completed", "completed");
    private static final DateTimeFormatter UTC_SECONDS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter CDA_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssxx");

    private final JsonNode order;
    private final JsonNode patient;
    private final JsonNode visit;
    private final JsonNode note;
    private final JsonNode clinician;
    private final JsonNode practice;
    private final JsonNode recipient;
    private final JsonNode recipientPractice;
    private final JsonNode record;
    private final ZoneId zone;
    private final Instant now;
    private final String day;

    private ReferralRequest360x(JsonNode record, ZoneId zone, Instant now) {
        this.record = record;
        this.order = record.path("order");
        this.patient = record.path("patient");
        this.visit = record.path("visit");
        this.note = record.path("document");
        this.clinician = record.path("clinician");
        this.practice = record.path("practice");
        this.recipient = record.path("recipient");
        this.recipientPractice = record.path("recipient_practice");
        this.zone = zone;
        this.now = now;
        this.day = DateTimeFormatter.BASIC_ISO_DATE.format(local(note, "written_at").toLocalDate());
    }

    /**
     * @param record the referral as EhrRecords reads it
     * @param zone   the practice's time zone
     * @param now    when the message is made; the dates of the visit and the note come from the record
     */
    static Built build(JsonNode record, ZoneId zone, Instant now) {
        ReferralRequest360x r = new ReferralRequest360x(record, zone, now);
        for (String oid : List.of("patient_number_oid", "referral_number_oid")) {
            if (text(r.practice, oid).isEmpty()) {
                throw new BadDataException("The practice has no " + oid + ": 360X needs to know who gave the patient and referral numbers.");
            }
        }
        // The message names one patient and one author, taken from the order. The visit and the note must agree.
        same(r.visit, "patient_id", r.patient, "The visit belongs to another patient than the referral.");
        same(r.note, "visit_id", r.visit, "The note belongs to another visit than the referral.");
        same(r.note, "clinician_id", r.clinician, "The note was written by another clinician than the one who refers.");
        if (text(r.order, "seen_by").isEmpty()) {
            throw new BadDataException("The referral has no date by which the patient should be seen (seen_by). 360X needs one.");
        }
        String controlId = UUID.randomUUID().toString().replace("-", "").substring(0, 20);   // MSH-10 holds 20 characters
        String message = r.message(controlId);
        String document = r.referralNote();
        byte[] zip = new XdmPackage(record, now).write(message.getBytes(StandardCharsets.UTF_8), document.getBytes(StandardCharsets.UTF_8),
                r.utc(local(r.note, "written_at", zone).toInstant()));
        return new Built(controlId, message, document, zip);
    }

    private static void same(JsonNode row, String column, JsonNode other, String problem) {
        if (!text(row, column).equals(text(other, "id"))) {
            throw new BadDataException(problem + " The message would name the wrong person, so it is not built.");
        }
    }

    // ------------------------------------------------------------------ HL7 v2

    private String message(String controlId) {
        List<String> s = new ArrayList<>();
        s.add(String.join("|", "MSH", "^~\\&", "", party(practice), "", party(recipientPractice), utc(now) + "+0000", "", "OMG^O19^OMG_O19",
                controlId, "P", "2.5.1", "", "", "NE", "NE", "", "@CHARSET@", "", "", "360X"));
        String phone = text(patient, "phone").replaceAll("\\D", "").replaceFirst("^1(?=\\d{10}$)", "");
        s.add(segment("PID", Map.of(1, "1", 3, v2(patient, "patient_number") + "^^^&" + text(practice, "patient_number_oid") + "&ISO^MR",
                5, v2(patient, "family_name") + "^" + v2(patient, "given_name") + "^^^^^L", 7, date(patient, "birth_date"), 8, v2(patient, "sex"),
                11, v2(patient, "street") + "^^" + v2(patient, "city") + "^" + v2(patient, "state") + "^" + v2(patient, "zip") + "^USA^H",
                13, phone.length() == 10 ? "^PRN^PH^^1^" + phone.substring(0, 3) + "^" + phone.substring(3) : "")));
        int n = 1;
        for (JsonNode c : record.path("coverage")) {
            String insured = text(c, "insured_family_name").isEmpty() ? "" : v2(c, "insured_family_name") + "^" + v2(c, "insured_given_name") + "^^^^^L";
            s.add(segment("IN1", Map.ofEntries(Map.entry(1, String.valueOf(n++)), Map.entry(2, v2(c, "plan_number") + "^" + v2(c, "plan")),
                    Map.entry(3, v2(c, "payer_number") + "^^^&" + text(c, "payer_number_oid") + "&ISO^" + v2(c, "payer_number_type")),
                    Map.entry(4, v2(c, "payer")), Map.entry(8, v2(c, "group_number")), Map.entry(12, date(c, "valid_from")), Map.entry(13, date(c, "valid_to")),
                    Map.entry(16, insured), Map.entry(17, RELATIONSHIP.getOrDefault(text(c, "relationship"), "")),
                    Map.entry(18, date(c, "insured_birth_date")), Map.entry(36, v2(c, "member_id")))));
        }
        String referral = v2(order, "id") + "^^" + text(practice, "referral_number_oid") + "^ISO";
        String orderer = v2(clinician, "npi") + "^" + v2(clinician, "family_name") + "^" + v2(clinician, "given_name") + "^^^" + v2(clinician, "prefix")
                + "^^^&" + NPI + "&ISO^L^^^NPI";
        s.add(segment("ORC", Map.of(1, "NW", 2, referral, 12, orderer)));
        s.add(segment("TQ1", Map.of(8, date(order, "seen_by"))));
        s.add(segment("OBR", Map.of(2, referral, 4, "57133-1^Referral note^LN^^^^^^^^^^^" + LOINC, 16, orderer, 31, "^" + v2(order, "reason"))));
        String message = String.join("\r", s) + "\r";
        boolean ascii = message.chars().allMatch(c -> c < 128);
        return message.replace("|@CHARSET@|", ascii ? "||" : "|UNICODE UTF-8|");
    }

    private static String party(JsonNode practice) {
        return v2(practice, "name") + "^" + text(practice, "oid") + "^ISO";
    }

    private static String segment(String name, Map<Integer, String> fields) {
        StringBuilder out = new StringBuilder(name);
        int last = fields.entrySet().stream().filter(f -> !f.getValue().isEmpty()).mapToInt(Map.Entry::getKey).max().orElse(0);
        for (int i = 1; i <= last; i++) {
            out.append('|').append(fields.getOrDefault(i, ""));
        }
        return out.toString();
    }

    static String v2(JsonNode row, String column) {
        return text(row, column).replace("\\", "\\E\\").replace("|", "\\F\\").replace("^", "\\S\\").replace("&", "\\T\\").replace("~", "\\R\\")
                .replace("\r\n", "\n").replace('\r', '\n').replace("\n", "\\.br\\");
    }

    // ------------------------------------------------------------------- C-CDA

    private String referralNote() {
        String mrn = "<id root=\"" + text(practice, "patient_number_oid") + "\" extension=\"" + x(patient, "patient_number") + "\"/>";
        String npi = "<id root=\"" + NPI + "\" extension=\"" + x(clinician, "npi") + "\"/>";
        String own = phone(text(clinician, "phone").isEmpty() ? practice : clinician, "WP");
        String when = CDA_TIME.format(local(note, "written_at"));
        String sex = text(patient, "sex");
        String gender = switch (sex) {
            case "F" -> code("F", "2.16.840.1.113883.5.1", "Female", "administrativeGenderCode");
            case "M" -> code("M", "2.16.840.1.113883.5.1", "Male", "administrativeGenderCode");
            default -> "<administrativeGenderCode nullFlavor=\"" + (sex.equals("O") ? "OTH" : "UNK") + "\"/>";
        };
        String language = text(patient, "language").isEmpty() ? "" : "<languageCommunication><languageCode code=\"" + x(patient, "language")
                + "\"/><preferenceInd value=\"true\"/></languageCommunication>";
        List<String> out = new ArrayList<>(List.of(
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
                "<ClinicalDocument xmlns=\"urn:hl7-org:v3\" xmlns:sdtc=\"urn:hl7-org:sdtc\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">",
                "<realmCode code=\"US\"/><typeId root=\"2.16.840.1.113883.1.3\" extension=\"POCD_HD000040\"/>",
                template("2.16.840.1.113883.10.20.22.1.1", "2015-08-01"), template("2.16.840.1.113883.10.20.22.1.14", "2015-08-01"),
                "<id root=\"" + UUID.randomUUID() + "\"/>", code("57133-1", LOINC, "Referral note", "code"),
                "<title>Referral Note: " + x(order, "title") + "</title>", "<effectiveTime value=\"" + when + "\"/>",
                code("N", "2.16.840.1.113883.5.25", "Normal", "confidentialityCode"), "<languageCode code=\"en-US\"/>",
                "<recordTarget><patientRole>" + mrn + address(patient, "HP") + phone(patient, "HP") + "<patient><name use=\"L\"><given>"
                        + x(patient, "given_name") + "</given><family>" + x(patient, "family_name") + "</family></name>" + gender
                        + "<birthTime value=\"" + date(patient, "birth_date") + "\"/>" + background("raceCode", "race")
                        + background("ethnicGroupCode", "ethnicity") + language + "</patient>" + organization(practice, "providerOrganization") + "</patientRole></recordTarget>",
                "<author><time value=\"" + when + "\"/><assignedAuthor>" + npi + code(text(clinician, "specialty_nucc"), NUCC, text(clinician, "specialty"), "code")
                        + address(practice, "WP") + own + "<assignedPerson>" + person(clinician) + "</assignedPerson>"
                        + organization(practice, "representedOrganization") + "</assignedAuthor></author>",
                "<custodian><assignedCustodian>" + organization(practice, "representedCustodianOrganization") + "</assignedCustodian></custodian>",
                "<informationRecipient><intendedRecipient><informationRecipient>" + person(recipient) + "</informationRecipient><receivedOrganization><name>"
                        + x(recipientPractice, "name") + "</name></receivedOrganization></intendedRecipient></informationRecipient>",
                "<legalAuthenticator><time value=\"" + when + "\"/><signatureCode code=\"S\"/><assignedEntity>" + npi + address(practice, "WP")
                        + own + "<assignedPerson>" + person(clinician) + "</assignedPerson></assignedEntity></legalAuthenticator>",
                "<participant typeCode=\"CALLBCK\"><time value=\"" + day + "\"/><associatedEntity classCode=\"ASSIGNED\">" + npi + address(practice, "WP")
                        + own + "<associatedPerson>" + person(clinician) + "</associatedPerson><scopingOrganization><name>"
                        + x(practice, "name") + "</name></scopingOrganization></associatedEntity></participant>",
                "<componentOf><encompassingEncounter><id root=\"" + idOf("visit", text(visit, "id")) + "\"/><effectiveTime><low value=\""
                        + CDA_TIME.format(local(visit, "started_at")) + "\"/></effectiveTime><location><healthCareFacility><id root=\"" + text(practice, "oid")
                        + "\"/></healthCareFacility></location></encompassingEncounter></componentOf>"));
        List<String> sections = new ArrayList<>();
        sections.add(reason());
        if (!text(note, "history").isEmpty()) {
            sections.add(section("1.3.6.1.4.1.19376.1.5.3.1.3.4", null, "10164-2", "History of present illness", "History of Present Illness",
                    "<paragraph>" + x(note, "history") + "</paragraph>", ""));
        }
        sections.add(problems());
        sections.add(medications());
        sections.add(allergies());
        if (!text(patient, "birth_sex").isEmpty()) {
            sections.add(birthSex());
        }
        if (!text(note, "assessment").isEmpty()) {
            sections.add(section("2.16.840.1.113883.10.20.22.2.9", "2014-06-09", "51847-2", "Assessment and plan", "Assessment and Plan",
                    items(List.of(text(note, "assessment").split("\n"))), ""));
        }
        List<String> insurance = new ArrayList<>();
        for (JsonNode c : record.path("coverage")) {
            String from = text(c, "valid_from");
            String to = text(c, "valid_to");
            insurance.add(text(c, "kind") + (text(c, "plan").isEmpty() ? "" : ": " + text(c, "plan")) + ". Payer: " + text(c, "payer") + ". Member ID: "
                    + text(c, "member_id") + "." + (from.isEmpty() && to.isEmpty() ? "" : " Valid" + (from.isEmpty() ? "" : " " + from) + (to.isEmpty() ? "" : " to " + to) + ".")
                    + (text(c, "group_number").isEmpty() ? "" : " Group: " + text(c, "group_number") + ".")
                    + (text(c, "insured_family_name").isEmpty() ? "" : " Insured person: " + (text(c, "insured_given_name") + " " + text(c, "insured_family_name")).strip()
                            + " (the patient's " + INSURED_IS.getOrDefault(text(c, "relationship"), "relative") + ")."));
        }
        if (!insurance.isEmpty()) {
            sections.add(section("2.16.840.1.113883.10.20.22.2.18", "2015-08-01", "48768-6", "Payers", "Insurance", items(insurance), ""));
        }
        out.add("<component><structuredBody>\n" + String.join("\n", sections.stream().map(s -> "<component>" + s + "</component>").toList())
                + "\n</structuredBody></component>");
        out.add("</ClinicalDocument>");
        return String.join("\n", out) + "\n";
    }

    /** The one entry that 360X always requires here: it carries the referral number. */
    private String reason() {
        String act = "<entry><act classCode=\"PCPR\" moodCode=\"INT\">" + template("2.16.840.1.113883.10.20.22.4.140", null)
                + "<id root=\"" + text(practice, "referral_number_oid") + "\" extension=\"" + x(order, "id") + "\"/>"
                + code("103696004", SNOMED, "Patient referral to specialist", "code") + "<text><reference value=\"#reason\"/></text>"
                + "<statusCode code=\"active\"/><effectiveTime value=\"" + day + "\"/>"
                + author() + "</act></entry>";
        return section("1.3.6.1.4.1.19376.1.5.3.1.3.1", "2014-06-09", "42349-1", "Reason for referral", "Reason for Referral",
                "<paragraph ID=\"reason\">" + x(order, "reason") + "</paragraph>", act);
    }

    private String problems() {
        return listSection("problem", "2.16.840.1.113883.10.20.22.2.5.1", "2015-08-01", "11450-4", "Problem list", "Problems", i -> {
            JsonNode p = record.path("problem").get(i);
            String ref = "<reference value=\"#problem" + (i + 1) + "\"/>";
            String icd = text(p, "icd10").isEmpty() ? "" : code(text(p, "icd10"), ICD10, text(p, "name"), "translation");
            String inner = "<originalText>" + name("problem", i + 1, p) + "</originalText>" + icd;
            String value = text(p, "snomed").isEmpty() ? "<value xsi:type=\"CD\" nullFlavor=\"OTH\">" + inner + "</value>"
                    : "<value xsi:type=\"CD\" code=\"" + x(p, "snomed") + "\" codeSystem=\"" + SNOMED + "\" displayName=\"" + x(p, "snomed_name") + "\">" + inner + "</value>";
            String onset = text(p, "onset").isEmpty() ? "<low nullFlavor=\"UNK\"/>" : "<low value=\"" + text(p, "onset").replace("-", "") + "\"/>";
            // C-CDA: a last day, also one that is not known, says that the problem is over.
            String end = text(p, "ended").isEmpty() ? text(p, "status").equals("resolved") ? "<high nullFlavor=\"UNK\"/>" : ""
                    : "<high value=\"" + text(p, "ended").replace("-", "") + "\"/>";
            return "<entry typeCode=\"DRIV\"><act classCode=\"ACT\" moodCode=\"EVN\">" + template("2.16.840.1.113883.10.20.22.4.3", "2015-08-01")
                    + "<id root=\"" + idOf("concern", text(p, "id")) + "\"/>" + code("CONC", "2.16.840.1.113883.5.6", "Concern", "code")
                    + "<statusCode code=\"active\"/><effectiveTime><low value=\"" + day + "\"/></effectiveTime>" + author()
                    + "<entryRelationship typeCode=\"SUBJ\"><observation classCode=\"OBS\" moodCode=\"EVN\">" + template("2.16.840.1.113883.10.20.22.4.4", "2015-08-01")
                    + "<id root=\"" + idOf("problem", text(p, "id")) + "\"/><code code=\"55607006\" codeSystem=\"" + SNOMED + "\" displayName=\"Problem\">"
                    + code("75326-9", LOINC, "Problem", "translation") + "</code><text>" + ref + "</text><statusCode code=\"completed\"/><effectiveTime>" + onset
                    + end + "</effectiveTime>" + value + author() + inactive(p, "2.16.840.1.113883.10.20.22.4.6") + "</observation></entryRelationship></act></entry>";
        });
    }

    /** Only "inactive" needs an entry of its own: "active" is what an entry without one says, and an end date says "resolved". */
    private static String inactive(JsonNode row, String template) {
        return !text(row, "status").equals("inactive") ? "" : "<entryRelationship typeCode=\"REFR\"><observation classCode=\"OBS\" moodCode=\"EVN\">"
                + template(template, null) + code("33999-4", LOINC, "Status", "code") + "<statusCode code=\"completed\"/>"
                + "<value xsi:type=\"CD\" code=\"73425007\" codeSystem=\"" + SNOMED + "\" displayName=\"Inactive\"/></observation></entryRelationship>";
    }

    private String medications() {
        return listSection("medication", "2.16.840.1.113883.10.20.22.2.1.1", "2014-06-09", "10160-0", "History of medication use", "Medications", i -> {
            JsonNode m = record.path("medication").get(i);
            String ref = "<reference value=\"#medication" + (i + 1) + "\"/>";
            String original = "<originalText>" + name("medication", i + 1, m) + "</originalText>";
            String drug = text(m, "rxnorm").isEmpty() ? "<code nullFlavor=\"OTH\">" + original + "</code>"
                    : "<code code=\"" + x(m, "rxnorm") + "\" codeSystem=\"" + RXNORM + "\" displayName=\"" + x(m, "rxnorm_name") + "\">" + original + "</code>";
            String from = text(m, "started").isEmpty() ? "<low nullFlavor=\"UNK\"/>" : "<low value=\"" + date(m, "started") + "\"/>";
            String to = text(m, "ended").isEmpty() ? "" : "<high value=\"" + date(m, "ended") + "\"/>";
            String dose = text(m, "dose").isEmpty() ? "<doseQuantity nullFlavor=\"UNK\"/>" : "<doseQuantity value=\"" + m.get("dose").decimalValue().toPlainString() + "\""
                    + (text(m, "dose_unit").isEmpty() ? "" : " unit=\"" + x(m, "dose_unit") + "\"") + "/>";
            return "<entry typeCode=\"DRIV\"><substanceAdministration classCode=\"SBADM\" moodCode=\"EVN\">" + template("2.16.840.1.113883.10.20.22.4.16", "2014-06-09")
                    + "<id root=\"" + idOf("medication", text(m, "id")) + "\"/><text>" + ref + "</text><statusCode code=\"" + DRUG_STATUS.getOrDefault(text(m, "status"), "active") + "\"/>"
                    + "<effectiveTime xsi:type=\"IVL_TS\">" + from + to + "</effectiveTime>" + dose
                    + "<consumable><manufacturedProduct classCode=\"MANU\">" + template("2.16.840.1.113883.10.20.22.4.23", "2014-06-09")
                    + "<manufacturedMaterial>" + drug + "</manufacturedMaterial></manufacturedProduct></consumable>" + author() + directions(m, i + 1) + prescription(m)
                    + "</substanceAdministration></entry>";
        });
    }

    /** The words on the label, in C-CDA's own place for them. */
    private static String directions(JsonNode m, int number) {
        return text(m, "directions").isEmpty() ? "" : "<entryRelationship typeCode=\"COMP\"><substanceAdministration classCode=\"SBADM\" moodCode=\""
                + "EVN\">" + template("2.16.840.1.113883.10.20.22.4.147", null) + code("76662-6", LOINC, "Instructions Medication", "code")
                + "<text><reference value=\"#directions" + number + "\"/></text><consumable><manufacturedProduct><manufacturedLabeledDrug nullFlavor=\"NA\"/>"
                + "</manufacturedProduct></consumable></substanceAdministration></entryRelationship>";
    }

    /** Who prescribed the drug, and when. Only if the record says so: who wrote the list need not be the prescriber. */
    private String prescription(JsonNode m) {
        JsonNode by = m.path("prescriber");
        if (text(by, "npi").isEmpty()) {
            return "";
        }
        String on = text(m, "prescribed_on").isEmpty() ? "<time nullFlavor=\"UNK\"/>" : "<time value=\"" + date(m, "prescribed_on") + "\"/>";
        return "<entryRelationship typeCode=\"REFR\"><supply classCode=\"SPLY\" moodCode=\"INT\">" + template("2.16.840.1.113883.10.20.22.4.17", "2014-06-09")
                + "<id root=\"" + idOf("prescription", text(m, "id")) + "\"/><statusCode code=\"completed\"/><author>" + template("2.16.840.1.113883.10.20.22.4.119", null)
                + on + "<assignedAuthor><id root=\"" + NPI + "\" extension=\"" + x(by, "npi") + "\"/>" + code(text(by, "specialty_nucc"), NUCC, text(by, "specialty"), "code")
                + "<assignedPerson>" + person(by) + "</assignedPerson></assignedAuthor></author></supply></entryRelationship>";
    }

    /** Where the name of a problem or a drug stands: in an element of its own if the line says more about it than a note. */
    private static String name(String table, int number, JsonNode row) {
        return "<reference value=\"#" + table + number + (saysMore(row) ? "-name" : "") + "\"/>";
    }

    private static boolean saysMore(JsonNode row) {
        return !text(row, "directions").isEmpty() || details(row).size() > (text(row, "note").isEmpty() ? 0 : 1);
    }

    /** What a person reads after the name of a problem or a drug. An empty column adds nothing. */
    private static List<String> details(JsonNode row) {
        List<String> out = new ArrayList<>();
        if (!text(row, "note").isEmpty()) {
            out.add(text(row, "note"));
        }
        if (!text(row, "dose").isEmpty()) {
            out.add("dose " + (row.get("dose").decimalValue().toPlainString() + " " + text(row, "dose_unit")).strip());
        }
        if (!text(row, "started").isEmpty()) {
            out.add("since " + text(row, "started"));
        }
        if (!List.of("", "active").contains(text(row, "status"))) {
            out.add(text(row, "status"));
        }
        if (!text(row, "ended").isEmpty()) {
            out.add("until " + text(row, "ended"));
        }
        if (!text(row.path("prescriber"), "npi").isEmpty()) {
            out.add("prescribed by " + text(row.path("prescriber"), "given_name") + " " + text(row.path("prescriber"), "family_name")
                    + (text(row, "prescribed_on").isEmpty() ? "" : " on " + text(row, "prescribed_on")));
        }
        return out;
    }

    private String background(String tag, String column) {
        String value = text(patient, column + "_code");
        return List.of("", "ASKU", "UNK").contains(value) ? "<" + tag + " nullFlavor=\"" + (value.isEmpty() ? "NI" : value) + "\"/>"
                : code(value, CDC_RACE, text(patient, column), tag);
    }

    private String birthSex() {
        String sex = text(patient, "birth_sex");
        String words = sex.equals("F") ? "Female" : sex.equals("M") ? "Male" : "Unknown";
        String value = sex.equals("UNK") ? "<value xsi:type=\"CD\" nullFlavor=\"UNK\"/>"
                : "<value xsi:type=\"CD\" code=\"" + sex + "\" codeSystem=\"2.16.840.1.113883.5.1\" displayName=\"" + words + "\"/>";
        return section("2.16.840.1.113883.10.20.22.2.17", "2015-08-01", "29762-2", "Social history", "Social History",
                "<paragraph ID=\"birthsex\">Birth sex: " + words + "</paragraph>",
                "<entry><observation classCode=\"OBS\" moodCode=\"EVN\"><templateId root=\"2.16.840.1.113883.10.20.22.4.200\" extension=\"2016-06-01\"/>"
                        + code("76689-9", LOINC, "Sex assigned at birth", "code") + "<text><reference value=\"#birthsex\"/></text><statusCode code=\"completed\"/>"
                        + "<effectiveTime value=\"" + day + "\"/>" + value + "</observation></entry>");
    }

    /** A problem or medication list: each item's words in the text, and an entry that points to them. */
    private String listSection(String table, String root, String extension, String loinc, String loincName, String title, IntFunction<String> entry) {
        StringBuilder lines = new StringBuilder("<list>");
        StringBuilder entries = new StringBuilder();
        int n = 0;
        for (JsonNode row : record.path(table)) {
            entries.append(entry.apply(n++));
            List<String> details = details(row);
            lines.append("<item ID=\"").append(table).append(n).append("\">").append(saysMore(row) ? "<content ID=\"" + table + n + "-name\">" + x(row, "name") + "</content>" : x(row, "name"))
                    .append(xml(details.isEmpty() ? "" : " (" + String.join("; ", details) + ")"))
                    .append(text(row, "directions").isEmpty() ? "" : ". <content ID=\"directions" + n + "\">" + x(row, "directions") + "</content>").append("</item>");
        }
        if (n == 0) {
            throw new BadDataException("The record has no " + table + " entry. A Referral Note must have at least one.");
        }
        return section(root, extension, loinc, loincName, title, lines.append("</list>").toString(), entries.toString());
    }

    private String allergies() {
        StringBuilder words = new StringBuilder();
        StringBuilder entries = new StringBuilder();
        int n = 1;
        for (JsonNode a : record.path("allergy")) {
            String id = n == 1 ? "allergy" : "allergy" + n;
            n++;
            boolean none = a.path("none_known").asBoolean();
            String status = text(a, "status");
            String reaction = text(a, "reaction").isEmpty() ? "" : " Reaction: <content ID=\"" + id + "-reaction\">" + x(a, "reaction") + "</content>.";
            String more = reaction + (List.of("", "active").contains(status) ? "" : " Status: " + status + ".");
            words.append("<paragraph ID=\"").append(id).append("\">").append(more.isEmpty() ? x(a, "name") : "<content ID=\"" + id + "-name\">" + x(a, "name") + "</content>")
                    .append(".").append(more).append("</paragraph>");
            String original = "<originalText><reference value=\"#" + id + (more.isEmpty() ? "" : "-name") + "\"/></originalText>";
            String substance = none ? "<code nullFlavor=\"NA\"/>" : text(a, "code").isEmpty() ? "<code nullFlavor=\"OTH\">" + original + "</code>"
                    : "<code code=\"" + x(a, "code") + "\" codeSystem=\"" + (text(a, "code_system").equals("RxNorm") ? RXNORM : SNOMED) + "\" displayName=\""
                            + x(a, "code_name") + "\">" + original + "</code>";
            entries.append("<entry typeCode=\"DRIV\"><act classCode=\"ACT\" moodCode=\"EVN\">").append(template("2.16.840.1.113883.10.20.22.4.30", "2015-08-01"))
                    .append("<id root=\"").append(idOf("allergy-concern", text(a, "id"))).append("\"/>").append(code("CONC", "2.16.840.1.113883.5.6", "Concern", "code"))
                    .append("<statusCode code=\"active\"/><effectiveTime><low value=\"").append(day).append("\"/></effectiveTime>").append(author())
                    .append("<entryRelationship typeCode=\"SUBJ\"><observation classCode=\"OBS\" moodCode=\"EVN\"").append(none ? " negationInd=\"true\"" : "").append(">")
                    .append(template("2.16.840.1.113883.10.20.22.4.7", "2014-06-09")).append("<id root=\"").append(idOf("allergy", text(a, "id"))).append("\"/>")
                    .append(code("ASSERTION", "2.16.840.1.113883.5.4", "Assertion", "code")).append("<text><reference value=\"#").append(id)
                    .append("\"/></text><statusCode code=\"completed\"/><effectiveTime><low nullFlavor=\"").append(none ? "NA" : "UNK").append("\"/>")
                    .append(status.equals("resolved") ? "<high nullFlavor=\"UNK\"/>" : "").append("</effectiveTime>")
                    .append(none ? "<value xsi:type=\"CD\" code=\"416098002\" codeSystem=\"" + SNOMED + "\" displayName=\"Allergy to drug\"/>"
                            : "<value xsi:type=\"CD\" code=\"419199007\" codeSystem=\"" + SNOMED + "\" displayName=\"Allergy to substance\"/>")
                    .append(author()).append("<participant typeCode=\"CSM\"><participantRole classCode=\"MANU\"><playingEntity classCode=\"MMAT\">").append(substance)
                    .append("</playingEntity></participantRole></participant>").append(inactive(a, "2.16.840.1.113883.10.20.22.4.28")).append(reaction(a, id))
                    .append("</observation></entryRelationship></act></entry>");
        }
        if (n == 1) {
            throw new BadDataException("The record says nothing about allergies. A Referral Note must say which there are, or that none are known.");
        }
        return section("2.16.840.1.113883.10.20.22.2.6.1", "2015-08-01", "48765-2", "Allergies and adverse reactions", "Allergies", words.toString(), entries.toString());
    }

    private String reaction(JsonNode a, String id) {
        if (text(a, "reaction").isEmpty()) {
            return "";
        }
        String ref = "<reference value=\"#" + id + "-reaction\"/>";
        String value = text(a, "reaction_snomed").isEmpty() ? "nullFlavor=\"OTH\"" : "code=\"" + x(a, "reaction_snomed") + "\" codeSystem=\"" + SNOMED + "\" displayName=\""
                + (text(a, "reaction_snomed_name").isEmpty() ? x(a, "reaction") : x(a, "reaction_snomed_name")) + "\"";
        return "<entryRelationship typeCode=\"MFST\" inversionInd=\"true\"><observation classCode=\"OBS\" moodCode=\"EVN\">" + template("2.16.840.1.113883.10.20.22.4.9", "2014-06-09")
                + "<id root=\"" + idOf("reaction", text(a, "id")) + "\"/>" + code("ASSERTION", "2.16.840.1.113883.5.4", "Assertion", "code") + "<text>" + ref
                + "</text><statusCode code=\"completed\"/><effectiveTime><low nullFlavor=\"UNK\"/></effectiveTime><value xsi:type=\"CD\" " + value + "><originalText>" + ref
                + "</originalText></value></observation></entryRelationship>";
    }

    private String author() {
        return "<author>" + template("2.16.840.1.113883.10.20.22.4.119", null) + "<time value=\"" + day + "\"/><assignedAuthor><id root=\"" + NPI
                + "\" extension=\"" + x(clinician, "npi") + "\"/>" + code(text(clinician, "specialty_nucc"), NUCC, text(clinician, "specialty"), "code")
                + "</assignedAuthor></author>";
    }

    /** The same record gets the same id in every message. */
    private String idOf(String kind, String id) {
        return UUID.nameUUIDFromBytes((text(practice, "oid") + "/" + kind + "/" + id).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static String section(String root, String extension, String loinc, String loincName, String title, String text, String entries) {
        return "<section>" + template(root, extension) + code(loinc, LOINC, loincName, "code") + "<title>" + title + "</title>\n<text>" + text + "</text>" + entries + "</section>";
    }

    private static String items(List<String> lines) {
        StringBuilder out = new StringBuilder("<list>");
        for (String line : lines) {
            out.append("<item>").append(xml(line)).append("</item>");
        }
        return out.append("</list>").toString();
    }

    private static String template(String root, String extension) {
        String plain = "<templateId root=\"" + root + "\"/>";
        return extension == null ? plain : plain + "<templateId root=\"" + root + "\" extension=\"" + extension + "\"/>";
    }

    private static String code(String value, String system, String display, String tag) {
        return "<" + tag + " code=\"" + xml(value) + "\" codeSystem=\"" + system + "\" displayName=\"" + xml(display) + "\"/>";
    }

    private static String organization(JsonNode o, String tag) {
        String npi = text(o, "npi").isEmpty() ? "" : "<id root=\"" + NPI + "\" extension=\"" + x(o, "npi") + "\"/>";
        return "<" + tag + "><id root=\"" + text(o, "oid") + "\"/>" + npi + "<name>" + x(o, "name") + "</name>" + phone(o, "WP") + address(o, "WP") + "</" + tag + ">";
    }

    private static String address(JsonNode o, String use) {
        return "<addr use=\"" + use + "\"><streetAddressLine>" + x(o, "street") + "</streetAddressLine><city>" + x(o, "city") + "</city><state>" + x(o, "state")
                + "</state><postalCode>" + x(o, "zip") + "</postalCode><country>US</country></addr>";
    }

    private static String phone(JsonNode o, String use) {
        return "<telecom use=\"" + use + "\" value=\"tel:+1-" + x(o, "phone") + "\"/>";
    }

    private static String person(JsonNode p) {
        String suffix = text(p, "suffix").isEmpty() ? "" : "<suffix>" + x(p, "suffix") + "</suffix>";
        return "<name><given>" + x(p, "given_name") + "</given><family>" + x(p, "family_name") + "</family>" + suffix + "</name>";
    }

    // ----------------------------------------------------------------- helpers

    static String text(JsonNode row, String column) {
        JsonNode v = row.path(column);
        return v.isNull() || v.isMissingNode() ? "" : v.asText().strip();
    }

    private static String date(JsonNode row, String column) {
        String v = text(row, column);
        return v.isEmpty() ? "" : DateTimeFormatter.BASIC_ISO_DATE.format(LocalDate.parse(v));
    }

    private ZonedDateTime local(JsonNode row, String column) {
        return local(row, column, zone);
    }

    private static ZonedDateTime local(JsonNode row, String column, ZoneId zone) {
        return OffsetDateTime.parse(text(row, column)).atZoneSameInstant(zone);
    }

    private String utc(Instant t) {
        return UTC_SECONDS.format(t);
    }

    private static String x(JsonNode row, String column) {
        return xml(text(row, column));
    }

    /** Text or attribute value for XML. Characters that XML 1.0 cannot hold are left out. */
    static String xml(String s) {
        StringBuilder out = new StringBuilder();
        s.codePoints().filter(c -> c == '\t' || c == '\n' || c == '\r' || (c >= 0x20 && c <= 0xD7FF) || (c >= 0xE000 && c <= 0xFFFD) || c >= 0x10000)
                .forEach(c -> {
                    switch (c) {
                        case '&' -> out.append("&amp;");
                        case '<' -> out.append("&lt;");
                        case '>' -> out.append("&gt;");
                        case '"' -> out.append("&quot;");
                        default -> out.appendCodePoint(c);
                    }
                });
        return out.toString();
    }
}

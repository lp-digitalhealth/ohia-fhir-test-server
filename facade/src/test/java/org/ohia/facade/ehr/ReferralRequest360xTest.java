package org.ohia.facade.ehr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.ohia.facade.common.BadDataException;

/** The message built from the records against the reference message, 360x/uc08-kidney/01-request-coded in ohia-test-data. */
class ReferralRequest360xTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final ZoneId ZONE = ZoneId.of("America/New_York");
    /** When the reference message was sent. */
    static final Instant NOW = Instant.parse("2027-02-02T16:00:00Z");
    static final String SET = "IHE_XDM/SUBSET01/";

    /** What EhrRecords reads, put together from the record files. */
    static ObjectNode record() throws Exception {
        ObjectNode r = JSON.createObjectNode();
        JsonNode order = JSON.readTree(EhrFixtures.file("referral_order.json")).get(0);
        r.set("order", order);
        r.set("patient", row("patient", order.get("patient_id")));
        r.set("visit", row("visit", order.get("visit_id")));
        r.set("document", row("document", order.get("document_id")));
        r.set("clinician", row("clinician", order.get("ordered_by_id")));
        r.set("practice", row("practice", r.at("/clinician/practice_id")));
        r.set("recipient", row("clinician", order.get("refer_to_id")));
        r.set("recipient_practice", row("practice", r.at("/recipient/practice_id")));
        for (String t : new String[] {"coverage", "problem", "medication", "allergy"}) {
            r.set(t, JSON.readTree(EhrFixtures.file(t + ".json")));
        }
        return r;
    }

    static JsonNode row(String table, JsonNode id) throws Exception {
        for (JsonNode row : JSON.readTree(EhrFixtures.file(table + ".json"))) {
            if (row.get("id").equals(id)) {
                return row;
            }
        }
        throw new AssertionError(table + " " + id);
    }

    static byte[] reference(String name) throws Exception {
        try (InputStream in = ReferralRequest360xTest.class.getResourceAsStream("/uc08-kidney/01-request-coded/" + name)) {
            return in.readAllBytes();
        }
    }

    static Map<String, byte[]> unzip(byte[] zip) throws Exception {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                files.put(e.getName(), in.readAllBytes());
            }
        }
        return files;
    }

    /** Ids made for one message, and the hash and size that follow from them, are the only differences allowed. */
    static String withoutIds(String s) {
        return s.replaceAll("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", "UUID").replaceAll("2\\.25\\.\\d+", "UUID-OID")
                .replaceAll("(\\|OMG\\^O19\\^OMG_O19\\|)[^|]+", "$1CONTROL-ID")
                .replaceAll("(<rim:Slot name=\"(?:hash|size)\"><rim:ValueList><rim:Value>)[^<]+", "$1N").replaceAll("Created by: .*", "Created by: X");
    }

    static String utf8(byte[] b) {
        return new String(b, StandardCharsets.UTF_8);
    }

    @Test
    void theBuiltPackageIsTheReferencePackageApartFromIds() throws Exception {
        ReferralRequest360x.Built built = ReferralRequest360x.build(record(), ZONE, NOW);
        assertEquals(withoutIds(utf8(reference("message.hl7"))), withoutIds(built.hl7v2()));
        assertEquals(withoutIds(utf8(reference("document.xml"))), withoutIds(built.document()));
        Map<String, byte[]> want = unzip(reference("package.zip"));
        Map<String, byte[]> got = unzip(built.packageZip());
        assertEquals(want.keySet().stream().toList(), got.keySet().stream().toList());
        for (String name : want.keySet()) {
            assertEquals(withoutIds(utf8(want.get(name))), withoutIds(utf8(got.get(name))), name);
        }
    }

    /** Each value of a column that the story leaves empty, and what of it must be in the message or the note. */
    @Test
    void aValueInEachNewColumnIsSent() throws Exception {
        ObjectNode r = record();
        ((ObjectNode) r.get("clinician")).put("phone", "513-555-0177");
        ((ObjectNode) r.get("patient")).put("race_code", "2106-3").put("race", "White").put("ethnicity_code", "2186-5").put("ethnicity", "Not Hispanic or Latino").put("birth_sex", "F");
        ((ObjectNode) r.at("/coverage/0")).put("relationship", "child").put("group_number", "GRP-77").put("plan_number", "PLN-9")
                .put("insured_given_name", "Ruth").put("insured_family_name", "Allen").put("insured_birth_date", "1941-05-06");
        ((ObjectNode) r.at("/problem/0")).put("status", "resolved").put("ended", "2026-11-05");
        ((ObjectNode) r.at("/problem/1")).put("status", "inactive");
        ObjectNode drug = (ObjectNode) r.at("/medication/0");
        drug.put("dose", 5).put("dose_unit", "mg").put("directions", "One every morning").put("started", "2025-03-01").put("prescribed_on", "2025-02-27");
        drug.set("prescriber", ((ObjectNode) r.get("recipient").deepCopy()).put("family_name", "Wren"));
        ((ObjectNode) r.at("/medication/1")).put("status", "stopped").put("ended", "2026-10-01");
        ((ObjectNode) r.at("/allergy/0")).put("none_known", false).put("name", "Penicillin").put("code", "764146007").put("code_system", "SNOMED CT").put("code_name", "Penicillin")
                .put("reaction", "Hives").put("reaction_snomed", "126485001").put("reaction_snomed_name", "Urticaria").put("status", "inactive");
        ReferralRequest360x.Built built = ReferralRequest360x.build(r, ZONE, NOW);
        String in1 = built.hl7v2().lines().filter(l -> l.startsWith("IN1|1|")).findFirst().orElseThrow();
        for (String sent : new String[] {"PLN-9^Humana Medicare Advantage", "|GRP-77|", "|Allen^Ruth", "|PAR^Parent^HL70063|19410506"}) {
            assertTrue(in1.contains(sent), sent + " in " + in1);
        }
        for (String sent : new String[] {"513-555-0177", "2106-3", "2186-5", "76689-9", "GRP-77", "20261105", "73425007", "One every morning", "20250301", "20250227", "Wren", "20261001",
                "<doseQuantity value=\"5\" unit=\"mg\"/>", "764146007", "Hives", "126485001", "extension=\"2900000219\""}) {
            assertTrue(built.document().contains(sent), sent);
        }
    }

    @Test
    void theMetadataDescribesTheFilesThatAreInThePackage() throws Exception {
        ReferralRequest360x.Built built = ReferralRequest360x.build(record(), ZONE, NOW);
        Map<String, byte[]> files = unzip(built.packageZip());
        String metadata = utf8(files.get(SET + "METADATA.XML"));
        assertEquals(built.hl7v2(), utf8(files.get(SET + "DOC00001.HL7")));
        assertEquals(built.document(), utf8(files.get(SET + "DOC00002.XML")));
        for (String name : new String[] {"DOC00001.HL7", "DOC00002.XML"}) {
            byte[] content = files.get(SET + name);
            assertTrue(metadata.contains("<rim:Value>" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(content)) + "</rim:Value>"), name);
            assertTrue(metadata.contains("<rim:Value>" + content.length + "</rim:Value>"), name);
        }
        assertTrue(built.controlId().length() <= 20);
        assertNotEquals(built.controlId(), ReferralRequest360x.build(record(), ZONE, NOW).controlId());
    }

    @Test
    void separatorsMarkupAndOtherAlphabetsSurvive() throws Exception {
        ObjectNode r = record();
        ((ObjectNode) r.get("patient")).put("family_name", "O^Neil & \"Søn\" <x>");
        ((ObjectNode) r.get("order")).put("reason", "Line one\nA|B~C\\D");
        ReferralRequest360x.Built built = ReferralRequest360x.build(r, ZONE, NOW);
        assertTrue(built.hl7v2().contains("|O\\S\\Neil \\T\\ \"Søn\" <x>^Angela^"), built.hl7v2());
        assertTrue(built.hl7v2().contains("Line one\\.br\\A\\F\\B\\R\\C\\E\\D"), built.hl7v2());
        assertTrue(built.hl7v2().lines().findFirst().orElseThrow().contains("|UNICODE UTF-8|"));
        assertFalse(built.hl7v2().contains("\n"));
        var xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(built.document().getBytes(StandardCharsets.UTF_8)));
        assertEquals("O^Neil & \"Søn\" <x>", xml.getElementsByTagName("family").item(0).getTextContent());
        var metadata = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(unzip(built.packageZip()).get(SET + "METADATA.XML")));
        assertTrue(metadata.getDocumentElement().getTextContent().contains("PID-5|O\\S\\Neil \\T\\ \"Søn\" <x>^Angela^"));
    }

    @Test
    void aNoteOrVisitOfSomeoneElseIsRefused() throws Exception {
        for (String[] c : new String[][] {{"visit", "patient_id", "another patient"}, {"document", "visit_id", "another visit"}, {"document", "clinician_id", "another clinician"}}) {
            ObjectNode r = record();
            r.set(c[0], ((ObjectNode) r.get(c[0]).deepCopy()).put(c[1], "someone-else"));
            assertTrue(assertThrows(BadDataException.class, () -> ReferralRequest360x.build(r, ZONE, NOW)).getMessage().contains(c[2]), c[1]);
        }
    }

    @Test
    void anyWayToWriteAPhoneNumberAndMissingInsuranceDetailsWork() throws Exception {
        for (String phone : new String[] {"(513) 555-0142", "+1 513.555.0142", "513-555-0142"}) {
            ObjectNode r = record();
            r.set("patient", ((ObjectNode) r.get("patient").deepCopy()).put("phone", phone));
            assertTrue(ReferralRequest360x.build(r, ZONE, NOW).hl7v2().contains("|^PRN^PH^^1^513^5550142"), phone);
        }
        ObjectNode r = record();
        ((ObjectNode) r.get("coverage").get(0)).putNull("plan").putNull("valid_to");
        String document = ReferralRequest360x.build(r, ZONE, NOW).document();
        assertFalse(document.contains(": . Payer") || document.contains(" to ."), document);
    }

    @Test
    void aRowWithoutACodeGoesAsWordsAndNoCodeIsMadeUp() throws Exception {
        ObjectNode r = record();
        ((ObjectNode) r.get("problem").get(0)).putNull("snomed").putNull("snomed_name").putNull("icd10");
        ((ObjectNode) r.get("medication").get(0)).putNull("rxnorm").putNull("rxnorm_name");
        ArrayNode allergies = JSON.createArrayNode();
        allergies.add(((ObjectNode) r.get("allergy").get(0).deepCopy()).put("none_known", false).put("name", "Penicillin: hives"));
        r.set("allergy", allergies);
        String document = ReferralRequest360x.build(r, ZONE, NOW).document();
        assertTrue(document.contains("<value xsi:type=\"CD\" nullFlavor=\"OTH\"><originalText><reference value=\"#problem1\"/></originalText></value>"));
        assertTrue(document.contains("<manufacturedMaterial><code nullFlavor=\"OTH\"><originalText><reference value=\"#medication1\"/></originalText></code>"));
        assertTrue(document.contains("<paragraph ID=\"allergy\">Penicillin: hives.</paragraph>"));
        assertFalse(document.contains("negationInd"));
        assertTrue(document.contains("<code nullFlavor=\"OTH\"><originalText><reference value=\"#allergy\"/></originalText></code>"));
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(document.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void whatTheMessageNeedsAndTheRecordLacksIsSaidPlainly() throws Exception {
        ObjectNode noDate = record();
        ((ObjectNode) noDate.get("order")).putNull("seen_by");
        assertTrue(assertThrows(BadDataException.class, () -> ReferralRequest360x.build(noDate, ZONE, NOW)).getMessage().contains("seen_by"));
        ObjectNode allergy = record();
        allergy.set("allergy", JSON.createArrayNode());
        assertTrue(assertThrows(BadDataException.class, () -> ReferralRequest360x.build(allergy, ZONE, NOW)).getMessage().contains("allergies"));
    }
}

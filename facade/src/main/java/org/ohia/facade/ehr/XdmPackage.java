package org.ohia.facade.ehr;

import static org.ohia.facade.ehr.ReferralRequest360x.text;
import static org.ohia.facade.ehr.ReferralRequest360x.v2;
import static org.ohia.facade.ehr.ReferralRequest360x.xml;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The IHE XDM package of a referral request: README.TXT, INDEX.HTM, METADATA.XML and the two documents, as a ZIP file. */
final class XdmPackage {

    private static final String LOINC = "2.16.840.1.113883.6.1";
    private static final String SNOMED = "2.16.840.1.113883.6.96";
    private static final String FORMATS = "1.3.6.1.4.1.19376.1.2.3";
    private static final String APPROVED = "urn:oasis:names:tc:ebxml-regrep:StatusType:Approved";
    private static final String MESSAGE_FILE = "DOC00001.HL7";
    private static final String NOTE_FILE = "DOC00002.XML";

    private final JsonNode patient;
    private final JsonNode practice;
    private final JsonNode recipientPractice;
    private final JsonNode order;
    private final String submitted;
    private final String authors;
    private final String sourceId;
    private final String referral;

    XdmPackage(JsonNode record, Instant now) {
        this.patient = record.path("patient");
        this.practice = record.path("practice");
        this.recipientPractice = record.path("recipient_practice");
        this.order = record.path("order");
        this.submitted = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC).format(now);
        JsonNode c = record.path("clinician");
        this.authors = slot("authorPerson", v2(c, "npi") + "^" + v2(c, "family_name") + "^" + v2(c, "given_name") + "^^^" + v2(c, "prefix") + "^^^&"
                + ReferralRequest360x.NPI + "&ISO")
                + slot("authorInstitution", v2(practice, "name") + "^^^^^^^^^" + v2(practice, "oid"))
                + slot("authorTelecommunication", "^^Internet^" + v2(practice, "direct_address"));
        this.sourceId = v2(patient, "patient_number") + "^^^&" + v2(practice, "patient_number_oid") + "&ISO";
        this.referral = slot("urn:ihe:iti:xds:2013:referenceIdList",
                v2(order, "id") + "^^^&" + v2(practice, "referral_number_oid") + "&ISO^urn:ihe:iti:xds:2013:referral");
    }

    byte[] write(byte[] message, byte[] note, String noteTime) {
        String set = uuid();
        String first = uuid();
        String second = uuid();
        String metadata = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<lcm:SubmitObjectsRequest xmlns:lcm=\"urn:oasis:names:tc:ebxml-regrep:xsd:lcm:3.0\" "
                + "xmlns:rim=\"urn:oasis:names:tc:ebxml-regrep:xsd:rim:3.0\"><rim:RegistryObjectList>\n"
                + String.join("\n",
                        entry(first, MESSAGE_FILE, message, submitted, "x-application/hl7-v2+er7", "General clinical order",
                                new String[] {"OMG", "General clinical order", "2.16.840.1.113883.18.30"},
                                new String[] {"urn:ihe:pcc:360x:hl7:OMG:O19:2017", "General clinical order", FORMATS},
                                new String[] {"OMG_O19", "General clinical order message structure", "2.16.840.1.113883.18.214"}),
                        entry(second, NOTE_FILE, note, noteTime, "text/xml", "Referral note", new String[] {"57133-1", "Referral note", LOINC},
                                new String[] {"urn:hl7-org:sdwg:ccda-structuredBody:2.1", "C-CDA R2.1", FORMATS},
                                new String[] {"57133-1", "Referral note", LOINC}),
                        submissionSet(set), link(set, first), link(set, second))
                + "\n</rim:RegistryObjectList></lcm:SubmitObjectsRequest>\n";
        String id = xml(text(order, "id"));
        String index = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML Basic 1.1//EN\" \"http://www.w3.org/TR/xhtml-basic/xhtml-basic11.dtd\">\n"
                + "<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>Referral " + id + "</title></head><body><h1>Referral " + id + "</h1><p>From "
                + xml(text(practice, "name")) + ". Synthetic test data.</p><p>Patient " + xml(text(patient, "given_name") + " " + text(patient, "family_name")) + ", "
                + xml(text(patient, "patient_number")) + "</p><ul>" + listed(MESSAGE_FILE) + listed(NOTE_FILE)
                + "</ul><p><a href=\"README.TXT\">README.TXT</a></p></body></html>\n";
        String readme = "Created for: " + text(practice, "name") + ", " + text(practice, "phone") + "\r\nCreated by: OHIA FHIR test server, medical practice seat\r\n"
                + "Vendor: Oral Health Interoperability Alliance\r\nSynthetic test data. No real patient.\r\n\r\n"
                + "IHE_XDM/SUBSET01/METADATA.XML describes the files beside it.\r\nINDEX.HTM lists them.\r\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            put(zip, "README.TXT", readme.getBytes(StandardCharsets.UTF_8));
            put(zip, "INDEX.HTM", index.getBytes(StandardCharsets.UTF_8));
            put(zip, "IHE_XDM/SUBSET01/METADATA.XML", metadata.getBytes(StandardCharsets.UTF_8));
            put(zip, "IHE_XDM/SUBSET01/" + MESSAGE_FILE, message);
            put(zip, "IHE_XDM/SUBSET01/" + NOTE_FILE, note);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    /** One document. {@code kind}, {@code format} and {@code type} are each a code, its name and its system. */
    private String entry(String id, String file, byte[] content, String created, String mime, String title, String[] kind, String[] format, String[] type) {
        String person = v2(patient, "street") + "^^" + v2(patient, "city") + "^" + v2(patient, "state") + "^" + v2(patient, "zip") + "^USA";
        return "<rim:ExtrinsicObject id=\"" + id + "\" objectType=\"urn:uuid:7edca82f-054d-47f2-a032-9b2a5b5186c1\" mimeType=\"" + mime + "\" status=\"" + APPROVED + "\">"
                + slot("creationTime", created) + slot("hash", sha1(content)) + slot("languageCode", "en-US") + slot("size", String.valueOf(content.length))
                + slot("sourcePatientId", sourceId)
                + slot("sourcePatientInfo", "PID-3|" + sourceId, "PID-5|" + v2(patient, "family_name") + "^" + v2(patient, "given_name") + "^^^",
                        "PID-7|" + text(patient, "birth_date").replace("-", ""), "PID-8|" + v2(patient, "sex"), "PID-11|" + person)
                + slot("URI", file) + referral + label(title)
                + classification("93606bcf-9494-43ec-9b4e-a7748d1a838d", id, "", authors)
                + coded("41a5887f-8865-4c09-adf7-e362475b143a", id, kind)
                + coded("f4f85eac-e6cb-4883-b524-f2705394840f", id, "N", "Normal", "2.16.840.1.113883.5.25")
                + coded("a09d5840-386c-46f2-b5ad-9c3699a4309d", id, format)
                + coded("f33fb8ac-18af-42cc-ae0e-ed0b0bdb91e1", id, "35971002", "Ambulatory care site", SNOMED)
                + coded("cccf5598-8b07-4b77-a05e-ae952c785ead", id, text(practice, "practice_type_snomed"), text(practice, "practice_type"), SNOMED)
                + coded("f0306f51-975f-434e-a61c-c59651d33983", id, type)
                + external("2e82c1f6-a085-4c72-9da3-8640a32e42ab", id, oid(), "XDSDocumentEntry.uniqueId") + "</rim:ExtrinsicObject>";
    }

    private String submissionSet(String id) {
        return "<rim:RegistryPackage id=\"" + id + "\" status=\"" + APPROVED + "\">" + slot("submissionTime", submitted)
                + slot("intendedRecipient", v2(recipientPractice, "name") + "^^^^^^^^^" + v2(recipientPractice, "oid") + "||^^Internet^" + v2(recipientPractice, "direct_address"))
                + referral + label("Referral " + text(order, "id") + " XDM/1.0/DDM+360x")
                + classification("a7058bb9-b4e4-4307-ba5b-e3f0ab85e12d", id, "", authors)
                + coded("aa543740-bdda-424e-8c96-df4873be8500", id, "57133-1", "Referral note", LOINC)
                + external("554ac39e-e3fe-47fe-b233-965d2a147832", id, text(practice, "oid"), "XDSSubmissionSet.sourceId")
                + external("96fdda7c-d067-4183-912e-bf5ee74998a8", id, oid(), "XDSSubmissionSet.uniqueId") + "</rim:RegistryPackage>"
                + "<rim:Classification id=\"" + uuid() + "\" classifiedObject=\"" + id + "\" classificationNode=\"urn:uuid:a54d6aa5-d40d-43f9-88c5-b4633d873bdd\"/>";
    }

    private static String link(String set, String document) {
        return "<rim:Association id=\"" + uuid() + "\" associationType=\"urn:oasis:names:tc:ebxml-regrep:AssociationType:HasMember\" sourceObject=\"" + set
                + "\" targetObject=\"" + document + "\">" + slot("SubmissionSetStatus", "Original") + "</rim:Association>";
    }

    private static String slot(String name, String... values) {
        StringBuilder out = new StringBuilder("<rim:Slot name=\"" + name + "\"><rim:ValueList>");
        for (String v : values) {
            out.append("<rim:Value>").append(xml(v)).append("</rim:Value>");
        }
        return out.append("</rim:ValueList></rim:Slot>").toString();
    }

    private static String label(String text) {
        return "<rim:Name><rim:LocalizedString value=\"" + xml(text) + "\"/></rim:Name>";
    }

    private static String classification(String scheme, String target, String value, String inner) {
        return "<rim:Classification id=\"" + uuid() + "\" classificationScheme=\"urn:uuid:" + scheme + "\" classifiedObject=\"" + target + "\" nodeRepresentation=\""
                + xml(value) + "\">" + inner + "</rim:Classification>";
    }

    private static String coded(String scheme, String target, String... code) {
        return classification(scheme, target, code[0], slot("codingScheme", code[2]) + label(code[1]));
    }

    private static String external(String scheme, String target, String value, String name) {
        return "<rim:ExternalIdentifier id=\"" + uuid() + "\" identificationScheme=\"urn:uuid:" + scheme + "\" registryObject=\"" + target + "\" value=\"" + xml(value)
                + "\">" + label(name) + "</rim:ExternalIdentifier>";
    }

    private static String listed(String file) {
        return "<li><a href=\"IHE_XDM/SUBSET01/" + file + "\">" + file + "</a></li>";
    }

    private static void put(ZipOutputStream zip, String name, byte[] content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content);
        zip.closeEntry();
    }

    private static String uuid() {
        return "urn:uuid:" + UUID.randomUUID();
    }

    /** A UUID written as an object identifier: the public 2.25 range, which needs no registration. */
    private static String oid() {
        return "2.25." + new BigInteger(UUID.randomUUID().toString().replace("-", ""), 16);
    }

    private static String sha1(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(content));   // XDS metadata names SHA-1
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

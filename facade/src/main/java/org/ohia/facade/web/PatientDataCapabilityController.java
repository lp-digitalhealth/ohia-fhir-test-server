package org.ohia.facade.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import org.ohia.facade.config.FacadeProperties;
import org.ohia.facade.patientdata.PatientDataSearch;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The CapabilityStatement of the patient-data FHIR base, open (no token) like the others. It is built from the same table
 * the search code uses, so it cannot claim a search parameter the server does not honour. It says plainly that access is
 * the shared test token and that SMART App Launch is not implemented yet.
 */
@RestController
public class PatientDataCapabilityController {

    private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json;charset=UTF-8");
    private static final String US_CORE = "http://hl7.org/fhir/us/core/StructureDefinition/us-core-";
    /** The US Core profile each served type declares in the data (checked by the seed: every resource names a profile). */
    private static final Map<String, String> PROFILE = Map.ofEntries(Map.entry("Patient", "patient"), Map.entry("AllergyIntolerance", "allergyintolerance"),
            Map.entry("CarePlan", "careplan"), Map.entry("CareTeam", "careteam"), Map.entry("Coverage", "coverage"), Map.entry("DocumentReference", "documentreference"),
            Map.entry("Encounter", "encounter"), Map.entry("Goal", "goal"), Map.entry("Immunization", "immunization"), Map.entry("Location", "location"),
            Map.entry("Medication", "medication"), Map.entry("MedicationDispense", "medicationdispense"), Map.entry("MedicationRequest", "medicationrequest"),
            Map.entry("Organization", "organization"), Map.entry("Practitioner", "practitioner"), Map.entry("PractitionerRole", "practitionerrole"),
            Map.entry("Procedure", "procedure"), Map.entry("Provenance", "provenance"), Map.entry("RelatedPerson", "relatedperson"),
            Map.entry("Specimen", "specimen"), Map.entry("Device", "implantable-device"), Map.entry("ServiceRequest", "servicerequest"));

    private final String statement;

    public PatientDataCapabilityController(FacadeProperties props, ObjectMapper mapper) throws Exception {
        String base = props.publicBaseUrl().replaceAll("/+$", "");
        ObjectNode cs = mapper.createObjectNode();
        cs.put("resourceType", "CapabilityStatement");
        cs.put("status", "active");
        cs.put("date", "2026-12-17");
        cs.put("kind", "instance");
        cs.put("name", "OhiaPatientDataCapabilityStatement");
        cs.put("title", "OHIA test server: read-only patient data (US Core 6.1.0)");
        cs.put("publisher", "Oral Health Interoperability Alliance (test server)");
        cs.put("description", "TEST DATA ONLY. Read and search of two synthetic patient charts, to build and test a patient or provider application "
                + "against US Core 6.1.0. IMPLEMENTED TODAY: read and search-type, as listed. NOT IMPLEMENTED: SMART App Launch and OAuth "
                + "(access is one shared test token sent as 'Authorization: Bearer <token>', given by the organizers), Patient $everything, "
                + "bulk export, any write, history, and paging beyond _count/_offset.");
        cs.putObject("software").put("name", "OHIA FHIR test server facade");
        cs.putObject("implementation").put("description", "OHIA patient-data base").put("url", base + "/patient-data/fhir");
        cs.put("fhirVersion", "4.0.1");
        cs.putArray("format").add("application/fhir+json");
        cs.putArray("implementationGuide").add("http://hl7.org/fhir/us/core/ImplementationGuide/hl7.fhir.us.core|6.1.0");
        ObjectNode rest = cs.putArray("rest").addObject();
        rest.put("mode", "server");
        ObjectNode security = rest.putObject("security");
        security.put("description", "Shared bearer token for test use only. SMART App Launch is not implemented yet.");
        for (String type : PatientDataSearch.TYPES) {
            ObjectNode r = rest.withArray("resource").addObject();
            r.put("type", type);
            if (PROFILE.containsKey(type)) {
                r.put("profile", US_CORE + PROFILE.get(type));
            }
            ArrayNode interactions = r.putArray("interaction");
            interactions.addObject().put("code", "read");
            interactions.addObject().put("code", "search-type");
            if (type.equals("MedicationRequest") || type.equals("MedicationDispense")) {
                r.putArray("searchInclude").add(type + ":medication");
            }
            if (type.equals("Observation") || type.equals("Condition") || type.equals("Procedure") || type.equals("Immunization")
                    || type.equals("MedicationRequest") || type.equals("Patient") || type.equals("Encounter") || type.equals("DiagnosticReport")) {
                r.putArray("searchRevInclude").add("Provenance:target");
            }
            ArrayNode params = r.putArray("searchParam");
            PatientDataSearch.supported(type).forEach((name, kind) -> params.addObject().put("name", name).put("type", kind));
        }
        this.statement = mapper.writeValueAsString(cs);
    }

    @GetMapping("/patient-data/fhir/metadata")
    public ResponseEntity<String> metadata() {
        return ResponseEntity.ok().contentType(FHIR_JSON).cacheControl(CacheControl.noCache()).body(statement);
    }
}

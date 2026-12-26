package org.ohia.facade.ehr;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Reads the practice's records: the referral worklist, and everything one referral message is built from. */
@Component
public class EhrRecords {

    private final EhrDatabase database;
    private final ObjectMapper mapper;

    public EhrRecords(EhrDatabase database, ObjectMapper mapper) {
        this.database = database;
        this.mapper = mapper;
    }

    /** One line for each referral, the newest first, with how the last push ended. */
    public JsonNode worklist() {
        return database.inTransaction(db -> json(db.queryForObject("""
                SELECT coalesce(jsonb_agg(jsonb_build_object('id', o.id, 'patient', p.given_name || ' ' || p.family_name, 'title', o.title,
                       'seen_by', o.seen_by, 'ordered_at', o.ordered_at, 'refer_to', concat_ws(' ', c.given_name, c.family_name) || ', ' || r.name,
                       'last_push', (SELECT jsonb_build_object('at', m.created_at, 'outcome', m.outcome) FROM ehr.outbound_message m
                                     WHERE m.referral_order_id = o.id ORDER BY m.created_at DESC LIMIT 1))
                       ORDER BY o.ordered_at DESC, o.id), '[]')::text
                FROM ehr.referral_order o JOIN ehr.patient p ON p.id = o.patient_id
                JOIN ehr.clinician c ON c.id = o.refer_to_id JOIN ehr.practice r ON r.id = c.practice_id""", String.class)));
    }

    /**
     * The order with its patient, visit, note, both clinicians and practices, and the patient's lists. The names of the
     * fields are the names of the tables and columns.
     */
    public Optional<ObjectNode> referral(String id) {
        return database.inTransaction(db -> {
            List<String> found = db.queryForList("""
                    SELECT jsonb_build_object('order', to_jsonb(o), 'patient', to_jsonb(p), 'visit', to_jsonb(v), 'document', to_jsonb(d),
                           'clinician', to_jsonb(c), 'practice', to_jsonb(cp), 'recipient', to_jsonb(r), 'recipient_practice', to_jsonb(rp))::text
                    FROM ehr.referral_order o JOIN ehr.patient p ON p.id = o.patient_id
                    JOIN ehr.visit v ON v.id = o.visit_id JOIN ehr.document d ON d.id = o.document_id
                    JOIN ehr.clinician c ON c.id = o.ordered_by_id JOIN ehr.practice cp ON cp.id = c.practice_id
                    JOIN ehr.clinician r ON r.id = o.refer_to_id JOIN ehr.practice rp ON rp.id = r.practice_id
                    WHERE o.id = ?""", String.class, id);
            if (found.isEmpty()) {
                return Optional.<ObjectNode>empty();
            }
            ObjectNode record = (ObjectNode) json(found.get(0));
            String patient = record.path("patient").path("id").asText();
            for (String table : List.of("coverage", "problem", "medication", "allergy")) {
                record.set(table, list(db, table, patient));
            }
            return Optional.of(record);
        });
    }

    private JsonNode list(JdbcTemplate db, String table, String patient) {
        // A drug comes with whoever prescribed it, if the record names one.
        String row = table.equals("medication") ? "to_jsonb(t) || jsonb_build_object('prescriber', (SELECT to_jsonb(c) FROM ehr.clinician c WHERE c.id = t.prescriber_id))" : "to_jsonb(t)";
        return json(db.queryForObject("SELECT coalesce(jsonb_agg(" + row + " ORDER BY t.position, t.id), '[]')::text FROM ehr." + table
                + " t WHERE t.patient_id = ?", String.class, patient));
    }

    JsonNode json(String text) {
        try {
            return mapper.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}

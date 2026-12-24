package org.ohia.facade.ehr;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.config.EhrProperties;
import org.ohia.facade.seed.RemoteFetcher;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.NonTransientDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Loads the practice's records (UC08: Angela Brooks at the kidney practice) from the data repository at a PINNED
 * commit into the tables of schema {@code ehr}. All files are fetched and checked first and stored in one transaction,
 * so a bad file changes nothing. Loading the same version again changes nothing either.
 */
@Service
public class EhrSeedService {

    private static final int MAX_BYTES = 500_000;
    /** One file for each table, in the order in which they refer to each other. */
    static final List<String> TABLES = List.of("practice", "clinician", "patient", "coverage", "problem", "medication", "allergy",
            "visit", "document", "referral_order");
    /** Lists of a patient: an entry that is no longer in the file is removed. An old allergy must not stay behind. */
    private static final Set<String> LISTS = Set.of("coverage", "problem", "medication", "allergy");

    /** @param rows rows in each file; @param changed rows added, updated or removed by this load */
    public record SeedResult(String useCase, String ref, Map<String, Integer> rows, int changed) {
    }

    private final EhrProperties props;
    private final RemoteFetcher fetcher;
    private final EhrDatabase database;
    private final ObjectMapper mapper;

    public EhrSeedService(EhrProperties props, RemoteFetcher fetcher, EhrDatabase database, ObjectMapper mapper) {
        this.props = props;
        this.fetcher = fetcher;
        this.database = database;
        this.mapper = mapper;
    }

    /** Loads the pinned commit, or {@code ref} when it is not null (the newest commit, see DataVersion). */
    public SeedResult seedUc08(String ref) {
        String version = ref == null ? props.dataRef() : ref;
        Map<String, JsonNode> files = new LinkedHashMap<>();
        Map<String, Integer> rows = new LinkedHashMap<>();
        for (String table : TABLES) {
            JsonNode file = read(version, table);
            files.put(table, file);
            rows.put(table, file.size());
        }
        int changed = database.inTransaction(db -> {
            int n = 0;
            for (Map.Entry<String, JsonNode> f : files.entrySet()) {
                try {
                    n += store(db, f.getKey(), f.getValue(), files.get("patient"));
                } catch (DataAccessResourceFailureException e) {
                    throw e;
                } catch (NonTransientDataAccessException e) {
                    throw new BadDataException(f.getKey() + ".json does not fit its table: " + e.getMostSpecificCause().getMessage());
                }
            }
            return n;
        });
        return new SeedResult("uc08", version, rows, changed);
    }

    private JsonNode read(String version, String table) {
        String path = props.recordsPath() + "/" + table + ".json";
        JsonNode file;
        try {
            file = mapper.readTree(fetcher.fetch(props.dataBaseUrl() + "/" + version + "/" + path, MAX_BYTES));
        } catch (IOException e) {
            throw new BadDataException(path + " is not valid JSON.");
        }
        if (file == null || !file.isArray() || file.isEmpty()) {
            throw new BadDataException(path + " is not a list of rows.");
        }
        Set<String> ids = new LinkedHashSet<>();
        for (JsonNode row : file) {
            if (!row.path("id").isTextual() || !ids.add(row.get("id").asText())) {
                throw new BadDataException(path + " has a row without an id, or an id twice.");
            }
        }
        return file;
    }

    private int store(JdbcTemplate db, String table, JsonNode file, JsonNode patients) {
        List<String> columns = db.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_schema = 'ehr' AND table_name = ? ORDER BY ordinal_position", String.class, table);
        for (JsonNode row : file) {
            Set<String> given = new TreeSet<>();
            row.fieldNames().forEachRemaining(given::add);
            if (!given.equals(new TreeSet<>(columns))) {
                throw new BadDataException(table + ".json, row " + row.get("id").asText() + ": its columns " + given + " are not those of the table " + new TreeSet<>(columns) + ".");
            }
        }
        // The names come from the database itself and from TABLES, never from a request or a file.
        String set = String.join(", ", columns.stream().filter(c -> !c.equals("id")).map(c -> "\"" + c + "\" = excluded.\"" + c + "\"").toList());
        String json = file.toString();
        int n = db.update("INSERT INTO ehr." + table + " AS t SELECT * FROM jsonb_populate_recordset(NULL::ehr." + table + ", ?::jsonb) "
                + "ON CONFLICT (id) DO UPDATE SET " + set + " WHERE t.* IS DISTINCT FROM excluded.*", json);
        if (LISTS.contains(table)) {
            n += db.update("DELETE FROM ehr." + table + " t USING jsonb_array_elements(?::jsonb) r WHERE t.patient_id = r->>'id' "
                    + "AND NOT EXISTS (SELECT 1 FROM jsonb_array_elements(?::jsonb) k WHERE k->>'id' = t.id)", patients.toString(), json);
        }
        return n;
    }
}

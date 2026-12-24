package org.ohia.facade.config;

import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The medical practice's own records (the EHR seat of UC08). Bound from {@code facade.ehr}.
 *
 * @param jdbcUrl     the PostgreSQL database that holds the schema {@code ehr}; blank turns the seat off
 * @param user        the database user that owns that schema and can see nothing else
 * @param password    its password; blank turns the seat off
 * @param dataBaseUrl base URL that serves raw files of the data repository
 * @param dataRef     the pinned commit of the data repository (never a moving branch)
 * @param recordsPath folder that holds one JSON file for each table
 * @param timeZone    the practice's time zone, for the times in its documents
 * @param bridge      the 360X bridge that a referral goes to when no other is named
 */
@ConfigurationProperties(prefix = "facade.ehr")
public record EhrProperties(String jdbcUrl, String user, String password, String dataBaseUrl, String dataRef, String recordsPath, ZoneId timeZone,
        Bridge bridge) {

    /**
     * @param clientId its entry in the tester registry
     * @param url      its address
     * @param token    the token this server signs in with; sent to exactly this address and to no other
     */
    public record Bridge(String clientId, String url, String token) {
        @Override
        public String toString() {
            return "Bridge[clientId=" + clientId + ", url=" + url + "]";   // never the token
        }
    }

    @Override
    public String toString() {
        return "EhrProperties[jdbcUrl=" + jdbcUrl + ", user=" + user + ", dataRef=" + dataRef + ", bridge=" + bridge + "]";   // never the password
    }
}

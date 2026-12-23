package org.ohia.facade.config;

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
 */
@ConfigurationProperties(prefix = "facade.ehr")
public record EhrProperties(String jdbcUrl, String user, String password, String dataBaseUrl, String dataRef, String recordsPath) {

    @Override
    public String toString() {
        return "EhrProperties[jdbcUrl=" + jdbcUrl + ", user=" + user + ", dataRef=" + dataRef + "]";   // never the password
    }
}

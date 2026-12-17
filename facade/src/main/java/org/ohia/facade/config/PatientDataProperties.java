package org.ohia.facade.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the patient charts for the read-only patient-data FHIR base come from. Bound from {@code facade.patient-data}.
 *
 * @param dataBaseUrl base URL that serves raw files of the data repository
 * @param dataRef     the pinned commit of the data repository (never a moving branch)
 * @param files       paths of the chart Bundles inside the data repository, each fetched at the pinned commit
 */
@ConfigurationProperties(prefix = "facade.patient-data")
public record PatientDataProperties(String dataBaseUrl, String dataRef, List<String> files) {

    public PatientDataProperties {
        files = files == null ? List.of() : List.copyOf(files);
    }
}

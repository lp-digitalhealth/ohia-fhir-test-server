package org.ohia.facade.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the treating practice's own record of the UC07 visit comes from (interactions 3 and 5). Bound from
 * {@code facade.practice-record}.
 *
 * @param dataBaseUrl base URL that serves raw files of the data repository
 * @param dataRef     the pinned commit of the data repository (never a moving branch)
 * @param bundle      path of the cumulative interaction-5 Bundle
 */
@ConfigurationProperties(prefix = "facade.practice-record")
public record PracticeRecordProperties(String dataBaseUrl, String dataRef, String bundle) {
}

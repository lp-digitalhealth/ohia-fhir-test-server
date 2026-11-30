package org.ohia.facade.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the payer's Provider Access data comes from. Bound from {@code facade.provider-access}.
 *
 * @param dataBaseUrl base URL that serves raw files of the data repository
 * @param dataRef     the pinned commit of the data repository (never a moving branch)
 * @param bundle      path, inside the data repository, of the transaction Bundle that holds the whole set
 */
@ConfigurationProperties(prefix = "facade.provider-access")
public record ProviderAccessProperties(String dataBaseUrl, String dataRef, String bundle) {
}

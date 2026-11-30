package org.ohia.facade.config;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where this server's own "referral closed" sample comes from (UC07 interaction 4: the treating practice reports back).
 * Bound from {@code facade.outcome}.
 *
 * @param dataBaseUrl base URL that serves raw files of the data repository
 * @param dataRef     the pinned commit of the data repository (never a moving branch)
 * @param bundle      path of the interaction-4 Bundle
 * @param payloads    the files its image lists point at: ARex content-entry id to file path
 */
@ConfigurationProperties(prefix = "facade.outcome")
public record OutcomeProperties(String dataBaseUrl, String dataRef, String bundle, Map<String, String> payloads) {

    public OutcomeProperties {
        payloads = payloads == null ? Map.of() : Map.copyOf(payloads);
    }
}

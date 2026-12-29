package org.ohia.facade.config;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where this server's own "referral closed" samples come from (interaction 4 of UC07 and of UC04a: the treating
 * practice reports back). Bound from {@code facade.outcome}.
 *
 * @param dataBaseUrl base URL that serves raw files of the data repository
 * @param dataRef     the pinned commit of the data repository (never a moving branch)
 * @param bundle      path of UC07's interaction-4 Bundle
 * @param payloads    the files its image lists point at: ARex content-entry id to file path
 * @param uc04a       the same two for UC04a
 */
@ConfigurationProperties(prefix = "facade.outcome")
public record OutcomeProperties(String dataBaseUrl, String dataRef, String bundle, Map<String, String> payloads, Sample uc04a) {

    public OutcomeProperties {
        payloads = payloads == null ? Map.of() : Map.copyOf(payloads);
        uc04a = uc04a == null ? new Sample(null, null) : uc04a;
    }

    public Sample uc07() {
        return new Sample(bundle, payloads);
    }

    /** One closed referral: its Bundle and the files its image lists point at. */
    public record Sample(String bundle, Map<String, String> payloads) {

        public Sample {
            payloads = payloads == null ? Map.of() : Map.copyOf(payloads);
        }
    }
}

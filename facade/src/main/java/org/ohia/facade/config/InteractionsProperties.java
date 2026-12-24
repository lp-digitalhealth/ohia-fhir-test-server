package org.ohia.facade.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Use cases that are loaded into HAPI as they stand in the data repository, one Bundle per interaction. Bound from
 * {@code facade.interactions}.
 *
 * @param dataBaseUrl base URL that serves raw files of the data repository
 * @param dataRef     the pinned commit of the data repository (never a moving branch)
 * @param uc05        paths of the UC05 interaction Bundles, in story order
 * @param uc08        paths of the UC08 interaction Bundles, in story order
 */
@ConfigurationProperties(prefix = "facade.interactions")
public record InteractionsProperties(String dataBaseUrl, String dataRef, List<String> uc05, List<String> uc08) {

    public InteractionsProperties {
        uc05 = uc05 == null ? List.of() : List.copyOf(uc05);
        uc08 = uc08 == null ? List.of() : List.copyOf(uc08);
    }

    /** The Bundles of one use case, {@code uc05} or {@code uc08}. */
    public List<String> paths(String useCase) {
        return switch (useCase) {
            case "uc05" -> uc05;
            case "uc08" -> uc08;
            default -> List.of();
        };
    }
}

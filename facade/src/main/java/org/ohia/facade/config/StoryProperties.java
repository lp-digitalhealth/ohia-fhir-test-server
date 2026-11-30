package org.ohia.facade.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where a use case's published story comes from: the cumulative interaction Bundles of the data repository, replayed
 * on the page for the seats this server cannot yet exchange with live. Bound from {@code facade.story}.
 *
 * @param dataBaseUrl base URL that serves raw files of the data repository
 * @param dataRef     the pinned commit of the data repository (never a moving branch)
 * @param uc03Steps   paths of the UC03 interaction Bundles, in story order
 */
@ConfigurationProperties(prefix = "facade.story")
public record StoryProperties(String dataBaseUrl, String dataRef, List<String> uc03Steps) {

    public StoryProperties {
        uc03Steps = uc03Steps == null ? List.of() : List.copyOf(uc03Steps);
    }
}

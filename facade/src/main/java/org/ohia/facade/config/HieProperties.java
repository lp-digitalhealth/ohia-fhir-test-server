package org.ohia.facade.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The HIE seat (UC03: "Connie"). Bound from {@code facade.hie}.
 *
 * @param name              what the routing hub is called on screen
 * @param organization      the hub's own Organization reference in the data
 * @param selfOrganizations organizations this server ALSO plays as a receiver: a Bundle addressed to one of them is
 *                          delivered inside this server (the first is the dental receiver of UC03)
 * @param sampleBundle      path of the UC03 referral Bundle used by the organizer's "route the sample" action; it is
 *                          read from the story data's base URL and pinned commit ({@code facade.story})
 */
@ConfigurationProperties(prefix = "facade.hie")
public record HieProperties(String name, String organization, List<String> selfOrganizations, String sampleBundle) {

    public HieProperties {
        name = name == null || name.isBlank() ? "Connie" : name;
        selfOrganizations = selfOrganizations == null ? List.of() : List.copyOf(selfOrganizations);
    }
}

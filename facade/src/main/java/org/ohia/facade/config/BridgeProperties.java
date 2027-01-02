package org.ohia.facade.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The 360X bridge that stores on this server's HAPI, asked inside the compose network (not at its public address).
 *
 * @param url   its base address; blank: the receiving practice's page shows no referrals from a bridge
 * @param token the token it asks for
 */
@ConfigurationProperties(prefix = "facade.bridge")
public record BridgeProperties(String url, String token) {
    @Override
    public String toString() {
        return "BridgeProperties[url=" + url + "]";   // never the token
    }
}

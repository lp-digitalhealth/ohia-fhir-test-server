package org.ohia.facade;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * OHIA test server facade. Runs beside HAPI; Caddy routes only /ode/** and /arex/** here.
 * The /fhir path never goes through this service.
 *
 * <p>Spring does not manage the one database connection: {@code EhrDatabase} opens it on first use, so this service
 * starts and does the rest of its work without a database.
 */
@SpringBootApplication(exclude = {DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class})
@ConfigurationPropertiesScan
public class FacadeApplication {
    public static void main(String[] args) {
        SpringApplication.run(FacadeApplication.class, args);
    }
}

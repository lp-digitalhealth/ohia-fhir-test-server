package org.ohia.facade.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** On the real web server: another way to write an address must not get past the token. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TokenFilterPathTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws Exception {
        String data = Files.createTempDirectory("path-test").toString();
        r.add("facade.data-dir", () -> data);
        r.add("facade.api-token", () -> "unit-test-token-123");
    }

    @LocalServerPort
    int port;

    private int get(String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/ode/clients", "/%6fde/clients", "/ode;x/clients", "/ode;a=b/%63lients", "/%68ie/x", "/patient-data/%66hir/Patient", "/patient-access;x/fhir/Patient",
        "/provider-access/fhir;x/Patient", "/payer;x/fhir/Task", "/%63ds-services/x", "/fhir/%45xplanationOfBenefit"})
    void everySpellingNeedsTheToken(String path) throws Exception {
        assertEquals(401, get(path));
    }

    @Test
    void whatIsOpenStaysOpen() throws Exception {
        assertEquals(200, get("/internal/health"));
        assertEquals(200, get("/patient-data/fhir/metadata"));
    }
}

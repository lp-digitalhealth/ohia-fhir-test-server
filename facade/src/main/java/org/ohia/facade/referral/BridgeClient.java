package org.ohia.facade.referral;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.ohia.facade.common.UpstreamException;
import org.ohia.facade.config.BridgeProperties;
import org.springframework.stereotype.Component;

/** Talks to the 360X bridge on the compose network, for the dentist's side. Its address is a setting, never a caller's. */
@Component
public class BridgeClient {

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final BridgeProperties props;
    private final ObjectMapper mapper;

    public BridgeClient(BridgeProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
    }

    public boolean configured() {
        return props.url() != null && !props.url().isBlank() && props.token() != null && !props.token().isBlank();
    }

    /** The record that the bridge keeps of each referral. It identifies patients: pass on only what is needed. */
    public JsonNode episodes() {
        return ask("/episodes", null).path("episodes");
    }

    /** The FHIR of one referral, as the bridge stored it. */
    public JsonNode inbox(String number) {
        return ask("/episodes/" + URLEncoder.encode(number, StandardCharsets.UTF_8).replace("+", "%20") + "/inbox", null);
    }

    /** The dental side changed a Task: the bridge makes the 360X answer for the sender. */
    public JsonNode taskEvent(JsonNode task) {
        return ask("/ode/task-event", mapper.createObjectNode().set("task", task));
    }

    private JsonNode ask(String path, JsonNode body) {
        String base = props.url().replaceAll("/+$", "");
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(60))
                .header("Accept", "application/json").header("Authorization", "Bearer " + props.token());
        if (body != null) {
            b.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
        }
        HttpResponse<String> resp;
        try {
            resp = http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UpstreamException("The 360X bridge did not answer. Try again in a moment.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UpstreamException("Interrupted while asking the 360X bridge", e);
        }
        JsonNode said;
        try {
            said = mapper.readTree(resp.body());
        } catch (JsonProcessingException e) {
            said = mapper.createObjectNode();
        }
        if (resp.statusCode() != 200) {
            String why = said.path("detail").asText("");
            throw new UpstreamException(resp.statusCode(), "The 360X bridge answered " + resp.statusCode() + (why.isEmpty() ? "." : ": " + why.substring(0, Math.min(400, why.length()))));
        }
        return said;
    }
}

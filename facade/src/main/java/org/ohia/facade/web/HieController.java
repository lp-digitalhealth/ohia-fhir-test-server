package org.ohia.facade.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.ohia.facade.common.BadDataException;
import org.ohia.facade.common.PayloadTooLargeException;
import org.ohia.facade.common.UpstreamException;
import org.ohia.facade.hie.HieService;
import org.ohia.facade.hie.HieStore;
import org.ohia.facade.receive.ReceiveService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The HIE seat's address and its custody log. {@code POST /hie/connie/fhir} is where a sender posts a referral Bundle
 * that should go through the HIE. Behind the shared token (interim), like /ode/**.
 */
@RestController
public class HieController {

    private static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");

    private final HieService service;
    private final HieStore store;
    private final ObjectMapper mapper;

    public HieController(HieService service, HieStore store, ObjectMapper mapper) {
        this.service = service;
        this.store = store;
        this.mapper = mapper;
    }

    /**
     * Answers as a FHIR transaction does: 200 with the receiver's transaction-response when it was delivered, or an
     * OperationOutcome (422 not routable, 502 the receiver refused it or could not be reached). {@code X-Route-Id}
     * names the custody record.
     */
    @PostMapping(value = {"/hie/connie/fhir", "/hie/connie/fhir/"}, consumes = {"application/json", "application/fhir+json"})
    public ResponseEntity<String> route(HttpServletRequest request) throws IOException {
        try {
            byte[] body = request.getInputStream().readNBytes(ReceiveService.MAX_BODY_BYTES + 1);
            if (body.length > ReceiveService.MAX_BODY_BYTES) {
                throw new PayloadTooLargeException("The payload is larger than " + ReceiveService.MAX_BODY_BYTES + " bytes.");
            }
            HieService.Routed routed = service.route(new String(body, StandardCharsets.UTF_8));
            HieStore.Route r = routed.route();
            if (!"delivered".equals(r.outcome())) {
                return outcome(HttpStatus.BAD_GATEWAY, "transient", "The HIE could not deliver to " + r.recipient() + ": " + r.outcome() + ".", r.id());
            }
            String answer = routed.transactionResponse() != null ? routed.transactionResponse()
                    : "{\"resourceType\":\"Bundle\",\"type\":\"transaction-response\"}";
            return ResponseEntity.ok().contentType(FHIR_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").header("X-Route-Id", r.id()).body(answer);
        } catch (BadDataException e) {
            return outcome(HttpStatus.UNPROCESSABLE_ENTITY, "invalid", e.getMessage(), null);
        } catch (PayloadTooLargeException e) {
            return outcome(HttpStatus.PAYLOAD_TOO_LARGE, "too-long", e.getMessage(), null);
        } catch (UpstreamException e) {
            return outcome(HttpStatus.BAD_GATEWAY, "exception", e.getMessage(), null);
        }
    }

    /** Organizer only: send this server's UC03 sample referral through the hub. */
    @PostMapping("/ode/admin/route-sample")
    public HieStore.Route routeSample(@RequestParam(defaultValue = "uc03") String useCase) {
        if (!"uc03".equalsIgnoreCase(useCase)) {
            throw new BadDataException("Only UC03 goes through the HIE seat.");
        }
        return service.routeSample().route();
    }

    /** The custody log, newest first; with receiptId, only the route that delivered that receipt. */
    @GetMapping("/ode/hie/routes")
    public ResponseEntity<List<HieStore.Route>> routes(@RequestParam(required = false) String receiptId, @RequestParam(defaultValue = "50") int limit) {
        List<HieStore.Route> all = store.recent(Math.max(1, Math.min(limit, 200)));
        List<HieStore.Route> shown = receiptId == null || receiptId.isBlank() ? all : all.stream().filter(r -> receiptId.equals(r.receiptId())).toList();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store").body(shown);
    }

    private ResponseEntity<String> outcome(HttpStatus status, String code, String text, String routeId) {
        ObjectNode oo = mapper.createObjectNode();
        oo.put("resourceType", "OperationOutcome");
        oo.putArray("issue").addObject().put("severity", "error").put("code", code).put("diagnostics", text);
        ResponseEntity.BodyBuilder b = ResponseEntity.status(status).contentType(FHIR_JSON).header(HttpHeaders.CACHE_CONTROL, "no-store");
        if (routeId != null) {
            b.header("X-Route-Id", routeId);
        }
        return b.body(oo.toString());
    }
}

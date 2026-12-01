package org.ohia.facade.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.ohia.facade.config.FacadeProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Protects the payer stub ({@code /payer/fhir/**} and {@code /cds-services/**}) with the shared bearer token, the interim
 * rule of this server. Caddy checks it too; this is the second lock. With no token configured, everything but discovery is
 * refused (fail closed). Open on purpose: {@code GET /payer/fhir/metadata}, {@code GET /cds-services} (a client must be able
 * to discover the services before it has credentials) and {@code OPTIONS}.
 *
 * <p>CDS Hooks expects the caller to present a signed JWT; that is not built, and the capability statement says so.
 */
@Component
public class PayerTokenFilter extends OncePerRequestFilter {

    private static final String FHIR = "/payer/fhir";
    private static final String CDS = "/cds-services";
    private static final String PREFIX = "Bearer ";
    private final byte[] expected;

    public PayerTokenFilter(FacadeProperties props) {
        String token = props.apiToken();
        this.expected = (token == null || token.isBlank()) ? null : token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        boolean fhir = path.equals(FHIR) || path.startsWith(FHIR + "/") || path.startsWith("/payer/benecare/") || path.startsWith("/payer/gainwell/");
        boolean cds = path.equals(CDS) || path.startsWith(CDS + "/");
        if (!fhir && !cds) {
            return true;
        }
        String method = request.getMethod();
        boolean read = method.equals("GET") || method.equals("HEAD");
        boolean discovery = read && (path.equals(FHIR + "/metadata") || path.equals(CDS) || path.equals(CDS + "/"));
        return discovery || method.equals("OPTIONS");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (expected != null && header != null && header.startsWith(PREFIX)) {
            byte[] presented = header.substring(PREFIX.length()).getBytes(StandardCharsets.UTF_8);
            if (MessageDigest.isEqual(expected, presented)) {
                chain.doFilter(request, response);
                return;
            }
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader("WWW-Authenticate", "Bearer");
        if (request.getRequestURI().startsWith(CDS)) {
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"Unauthorized: send Authorization: Bearer <token>.\"}");
        } else {
            response.setContentType("application/fhir+json");
            response.getWriter().write("{\"resourceType\":\"OperationOutcome\",\"issue\":[{\"severity\":\"error\",\"code\":\"login\","
                    + "\"details\":{\"text\":\"Unauthorized: send Authorization: Bearer <token>.\"}}]}");
        }
    }
}

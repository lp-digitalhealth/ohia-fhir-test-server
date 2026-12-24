package org.ohia.facade.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.util.UrlPathHelper;

/** The path as the controllers see it. */
final class RequestPath {

    private RequestPath() {
    }

    /**
     * Decoded, and without path parameters: {@code /%6fde/x} and {@code /ode;a/x} are both {@code /ode/x}. A filter that
     * compares the address as it was typed can be walked around.
     */
    static String of(HttpServletRequest request) {
        return UrlPathHelper.defaultInstance.getPathWithinApplication(request);
    }
}

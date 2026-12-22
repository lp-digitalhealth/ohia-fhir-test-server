package org.ohia.facade.web;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Serves the static viewer at /viewer/ (Spring Boot only serves a folder's index at the site root). */
@Controller
public class ViewerController {

    /**
     * The page names its style and script files relative to its own folder, so it only works with the final slash.
     * The address is relative on purpose: behind the TLS proxy this service does not know it was reached over https.
     */
    @GetMapping("/viewer")
    public ResponseEntity<Void> withoutTheSlash() {
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, "/viewer/").build();
    }

    @GetMapping("/viewer/")
    public String viewer() {
        return "forward:/viewer/index.html";
    }
}

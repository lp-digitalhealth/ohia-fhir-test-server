package org.ohia.facade.web;

import java.util.Map;
import org.ohia.facade.referral.BridgeReferrals;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** The receiving dental practice: referrals that came through the 360X bridge. Shared token, like all of /ode/**. */
@RestController
public class BridgeReferralController {

    private final BridgeReferrals referrals;

    public BridgeReferralController(BridgeReferrals referrals) {
        this.referrals = referrals;
    }

    @GetMapping("/ode/bridge/referrals")
    public Map<String, Object> list() {
        return referrals.list();
    }

    @GetMapping("/ode/bridge/referrals/{taskId}")
    public ResponseEntity<Map<String, Object>> open(@PathVariable String taskId) {
        return ResponseEntity.of(referrals.open(taskId));
    }

    @PostMapping("/ode/bridge/referrals/{taskId}/accept")
    public ResponseEntity<Map<String, Object>> accept(@PathVariable String taskId) {
        return ResponseEntity.of(referrals.accept(taskId));
    }
}

package org.ohia.facade.suite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The referral is pushed as a copy: the treating practice reports on the Task and never changes the ServiceRequest.
 * Only the referring practice, which created the referral, completes or revokes it.
 */
class ReferralLeftUnchangedTest {

    private static final ObjectMapper M = new ObjectMapper();

    private static List<JsonNode> closingBundle(String referralStatus) throws Exception {
        return List.of(
                M.readTree("{\"resourceType\":\"ServiceRequest\",\"id\":\"r1\",\"status\":\"" + referralStatus + "\"}"),
                M.readTree("{\"resourceType\":\"Task\",\"id\":\"t1\",\"status\":\"completed\",\"focus\":{\"reference\":\"ServiceRequest/r1\"},"
                        + "\"businessStatus\":{\"coding\":[{\"code\":\"outcome-final\"}]}}"));
    }

    private static SuiteRun.Test unchanged(String referralStatus) throws Exception {
        List<JsonNode> bundle = closingBundle(referralStatus);
        assertTrue(ReceivingSuite.isClosed(bundle));
        return ReceivingSuite.closing(bundle).stream().filter(t -> "RCV-5.6".equals(t.id())).findFirst().orElseThrow();
    }

    @Test
    void aTreatingPracticeThatLeavesTheReferralActivePasses() throws Exception {
        assertEquals(SuiteRun.PASS, unchanged("active").result());
    }

    @Test
    void aTreatingPracticeThatCompletesTheReferralFails() throws Exception {
        SuiteRun.Test t = unchanged("completed");
        assertEquals(SuiteRun.FAIL, t.result());
        assertTrue(t.message().contains("completed") && t.message().contains("referring practice"), t.message());
    }

    @Test
    void aTreatingPracticeThatRevokesTheReferralFails() throws Exception {
        assertEquals(SuiteRun.FAIL, unchanged("revoked").result());
    }
}

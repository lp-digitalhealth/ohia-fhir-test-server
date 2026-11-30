package org.ohia.facade.suite;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One exchange judged against one test suite. The tests are structural: they say whether the pieces an exchange needs
 * were present and whether each step of it happened. They do NOT validate resources against FHIR profiles.
 *
 * @param suite       "receiving" (a tester sent to this server) or "sending" (this server sent to a tester)
 * @param subjectId   the receipt id or the send id the tests were run against
 * @param otherParty  who was on the other end, as far as this server knows
 * @param at          when the exchange happened
 * @param evaluatedAt when these results were worked out; a later run can differ while a pull is still going on
 * @param notes       everything else this server recorded about the exchange, so that no finding is left out
 */
public record SuiteRun(String suite, String subjectId, String useCase, String referralId, String otherParty, Instant at,
        Instant evaluatedAt, Map<String, Integer> summary, List<Group> groups, List<String> notes) {

    public static final String PASS = "pass";
    public static final String FAIL = "fail";
    /** Not judged: it does not apply, an earlier step failed, or this server cannot check it. */
    public static final String SKIP = "skip";
    /** Nothing to judge yet: the other side has not done this step, and still can. */
    public static final String WAIT = "wait";

    /** A test as the catalog lists it, before any run. */
    public record Def(String id, String title, String description, String reference) {
    }

    public record Group(String id, String title, String description, List<Test> tests) {
    }

    /**
     * @param evidence the calls or recorded facts the result rests on, oldest first. Lines can quote what the other
     *                 side sent, so a page must insert them as text.
     */
    public record Test(String id, String title, String description, String reference, String result, String message,
            List<String> evidence) {
    }

    public static Test test(Def def, String result, String message, List<String> evidence) {
        return new Test(def.id(), def.title(), def.description(), def.reference(), result, message == null ? "" : message,
                evidence == null ? List.of() : List.copyOf(evidence));
    }

    public static Test test(Def def, String result, String message) {
        return test(def, result, message, List.of());
    }

    public static Map<String, Integer> summarize(List<Group> groups) {
        Map<String, Integer> s = new LinkedHashMap<>();
        for (String k : List.of(PASS, FAIL, SKIP, WAIT)) {
            s.put(k, 0);
        }
        for (Group g : groups) {
            for (Test t : g.tests()) {
                s.merge(t.result(), 1, Integer::sum);
            }
        }
        return s;
    }
}

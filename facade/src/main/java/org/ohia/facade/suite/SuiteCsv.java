package org.ohia.facade.suite;

import java.util.List;

/** Test results as CSV (RFC 4180), one row per test, for sharing with a partner. */
public final class SuiteCsv {

    private static final List<String> HEADER = List.of("Suite", "Use case", "Exchange id", "Referral id", "Other party", "Exchange time",
            "Test id", "Group", "Test", "Result", "Detail", "Reference", "Evaluated at", "Kind of check");

    private SuiteCsv() {
    }

    public static String of(List<SuiteRun> runs) {
        StringBuilder b = new StringBuilder("﻿");
        row(b, HEADER);
        for (SuiteRun run : runs) {
            for (SuiteRun.Group g : run.groups()) {
                for (SuiteRun.Test t : g.tests()) {
                    row(b, List.of(ReceivingSuite.ID.equals(run.suite()) ? "Receiving (you send to us)"
                            : OutgoingSuite.ID.equals(run.suite()) ? "Outgoing referral (troubleshooting, not sent)" : "Sending (we send to you)",
                            nz(run.useCase()), nz(run.subjectId()), nz(run.referralId()), nz(run.otherParty()), String.valueOf(run.at()), t.id(),
                            g.title(), t.title(), label(t.result()), t.message().trim(), nz(t.reference()), String.valueOf(run.evaluatedAt()),
                            "Structural only; not profile validation"));
                }
            }
        }
        return b.toString();
    }

    public static String label(String result) {
        return switch (result) {
            case SuiteRun.PASS -> "Pass";
            case SuiteRun.FAIL -> "Fail";
            case SuiteRun.WAIT -> "Waiting";
            default -> "Skipped";
        };
    }

    private static void row(StringBuilder b, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            b.append(i == 0 ? "" : ",").append(cell(cells.get(i)));
        }
        b.append("\r\n");
    }

    /**
     * Quotes every cell. Values can come from the other side, so one that a spreadsheet would read as a formula
     * (starting with = + - @, a tab or a carriage return) gets a leading apostrophe and is shown as text.
     */
    public static String cell(String raw) {
        String v = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ");
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}

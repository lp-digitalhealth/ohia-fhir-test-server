package org.ohia.facade.patientdata;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Search over the loaded patient charts, as FHIR defines it, for the parameters the US Core 6.1.0 CapabilityStatement asks
 * a server to support (the set the ONC (g)(10) test method exercises), per resource type. A comma means OR, a repeated
 * parameter means AND. Anything not supported is refused with a clear message, so a client is never told "no results" for
 * a question we did not understand. Pure logic: no state, no I/O.
 */
public final class PatientDataSearch {

    public static final int MAX_COUNT = 100;
    public static final int DEFAULT_COUNT = 50;

    enum Kind { TOKEN, REFERENCE, DATE, STRING }

    /** One search parameter: its kind and the element paths it reads (a "[x]" suffix means any type of a choice element). */
    record Param(Kind kind, String documentation, String... paths) {
    }

    private static final Map<String, Map<String, Param>> TABLE = new LinkedHashMap<>();

    private static void def(String type, Object... nameAndParam) {
        Map<String, Param> m = new LinkedHashMap<>();
        for (int i = 0; i < nameAndParam.length; i += 2) {
            m.put((String) nameAndParam[i], (Param) nameAndParam[i + 1]);
        }
        TABLE.put(type, m);
    }

    private static Param token(String... paths) {
        return new Param(Kind.TOKEN, null, paths);
    }

    private static Param ref(String... paths) {
        return new Param(Kind.REFERENCE, null, paths);
    }

    private static Param date(String... paths) {
        return new Param(Kind.DATE, null, paths);
    }

    private static Param str(String... paths) {
        return new Param(Kind.STRING, null, paths);
    }

    static {
        def("Patient", "identifier", token("identifier"), "name", str("name"), "family", str("name.family"), "given", str("name.given"),
                "birthdate", date("birthDate"), "gender", token("gender"));
        def("AllergyIntolerance", "patient", ref("patient"), "clinical-status", token("clinicalStatus"),
                "verification-status", token("verificationStatus"));
        def("CarePlan", "patient", ref("subject"), "category", token("category"), "status", token("status"), "intent", token("intent"),
                "date", date("period"));
        def("CareTeam", "patient", ref("subject"), "status", token("status"));
        def("Condition", "patient", ref("subject"), "category", token("category"), "clinical-status", token("clinicalStatus"),
                "verification-status", token("verificationStatus"), "code", token("code"), "onset-date", date("onset[x]"),
                "recorded-date", date("recordedDate"), "encounter", ref("encounter"));
        def("Coverage", "patient", ref("beneficiary"), "status", token("status"), "type", token("type"));
        def("Device", "patient", ref("patient"), "type", token("type"));
        def("DiagnosticReport", "patient", ref("subject"), "category", token("category"), "code", token("code"),
                "date", date("effective[x]", "issued"), "status", token("status"), "encounter", ref("encounter"));
        def("DocumentReference", "patient", ref("subject"), "category", token("category"), "type", token("type"), "date", date("date"),
                "period", date("context.period"), "status", token("status"), "identifier", token("identifier"));
        def("Encounter", "patient", ref("subject"), "class", token("class"), "date", date("period"), "identifier", token("identifier"),
                "status", token("status"), "type", token("type"), "location", ref("location.location"));
        def("Goal", "patient", ref("subject"), "lifecycle-status", token("lifecycleStatus"), "target-date", date("target.due[x]"));
        def("Immunization", "patient", ref("patient"), "date", date("occurrence[x]"), "status", token("status"),
                "vaccine-code", token("vaccineCode"));
        def("Location", "name", str("name"), "address", str("address"), "address-city", str("address.city"),
                "address-state", str("address.state"), "address-postalcode", str("address.postalCode"), "identifier", token("identifier"));
        def("Medication", "code", token("code"));
        def("MedicationDispense", "patient", ref("subject"), "status", token("status"), "type", token("type"));
        def("MedicationRequest", "patient", ref("subject"), "intent", token("intent"), "status", token("status"),
                "encounter", ref("encounter"), "authoredon", date("authoredOn"));
        def("Observation", "patient", ref("subject"), "category", token("category"), "code", token("code"),
                "date", date("effective[x]", "issued"), "status", token("status"), "encounter", ref("encounter"));
        def("Organization", "name", str("name"), "address", str("address"), "identifier", token("identifier"));
        def("Practitioner", "name", str("name"), "identifier", token("identifier"));
        def("PractitionerRole", "specialty", token("specialty"), "practitioner", ref("practitioner"));
        def("Procedure", "patient", ref("subject"), "code", token("code"), "date", date("performed[x]"), "status", token("status"),
                "encounter", ref("encounter"));
        def("Provenance", "target", ref("target"));
        def("RelatedPerson", "patient", ref("patient"), "name", str("name"), "relationship", token("relationship"));
        def("ServiceRequest", "patient", ref("subject"), "category", token("category"), "code", token("code"), "status", token("status"),
                "intent", token("intent"), "authored", date("authoredOn"), "requester", ref("requester"));
        def("Specimen", "patient", ref("subject"), "identifier", token("identifier"));
    }

    public static final Set<String> TYPES = java.util.Collections.unmodifiableSet(new LinkedHashSet<>(TABLE.keySet()));
    private static final Set<String> COMMON = Set.of("_id", "_count", "_offset", "_format", "_include", "_revinclude", "_lastUpdated");
    private static final Set<String> INCLUDES = Set.of("MedicationRequest:medication", "MedicationDispense:medication");
    private static final Set<String> REVINCLUDES = Set.of("Provenance:target");

    /** A search request the server cannot honour. Answered as 400 with an OperationOutcome. */
    public static final class BadSearch extends RuntimeException {
        public BadSearch(String message) {
            super(message);
        }
    }

    /** The matches (all of them), the requested page of them, the offset used, and the resources pulled in by include. */
    public record Result(List<JsonNode> matches, List<JsonNode> page, int offset, List<JsonNode> included) {
    }

    private PatientDataSearch() {
    }

    /** The search parameter names supported on a type, with their FHIR kind, for the capability statement. */
    public static Map<String, String> supported(String type) {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("_id", "token");
        out.put("_lastUpdated", "date");
        TABLE.get(type).forEach((n, p) -> out.put(n, p.kind().name().toLowerCase(Locale.ROOT)));
        return out;
    }

    public static Set<String> includes() {
        return new TreeSet<>(INCLUDES);
    }

    public static Set<String> revincludes() {
        return new TreeSet<>(REVINCLUDES);
    }

    public static Result search(String type, PatientDataStore.Snapshot all, Map<String, List<String>> params) {
        Map<String, Param> table = TABLE.get(type);
        List<Predicate<JsonNode>> filters = new ArrayList<>();
        int count = DEFAULT_COUNT;
        int offset = 0;
        List<String> include = new ArrayList<>();
        List<String> revinclude = new ArrayList<>();
        for (Map.Entry<String, List<String>> p : params.entrySet()) {
            String full = p.getKey();
            int colon = full.indexOf(':');
            String name = colon < 0 ? full : full.substring(0, colon);
            String modifier = colon < 0 ? null : full.substring(colon + 1);
            switch (name) {
                case "_count" -> count = number(p.getValue(), "_count", MAX_COUNT);
                case "_offset" -> offset = number(p.getValue(), "_offset", Integer.MAX_VALUE);
                case "_format" -> format(p.getValue());
                case "_include" -> include.addAll(p.getValue());
                case "_revinclude" -> revinclude.addAll(p.getValue());
                case "_id" -> and(name, p.getValue(), alt -> r -> alt.equals(r.path("id").asText()), filters);
                case "_lastUpdated" -> and(name, p.getValue(), alt -> dateMatch(alt, r -> ranges(r.path("meta").path("lastUpdated"))), filters);
                default -> {
                    Param spec = table.get(name);
                    if (spec == null) {
                        throw new BadSearch("The search parameter '" + name + "' is not supported on " + type + ". Supported: "
                                + String.join(", ", supported(type).keySet()) + ".");
                    }
                    if (modifier != null && !(spec.kind() == Kind.STRING && (modifier.equals("exact") || modifier.equals("contains")))) {
                        throw new BadSearch("The modifier ':" + modifier + "' is not supported on '" + name + "'.");
                    }
                    and(full, p.getValue(), alt -> predicate(spec, modifier, alt), filters);
                }
            }
        }
        for (String i : include) {
            if (!INCLUDES.contains(i)) {
                throw new BadSearch("_include '" + i + "' is not supported. Supported: " + String.join(", ", includes()) + ".");
            }
        }
        for (String i : revinclude) {
            if (!REVINCLUDES.contains(i)) {
                throw new BadSearch("_revinclude '" + i + "' is not supported. Supported: " + String.join(", ", revincludes()) + ".");
            }
        }
        List<JsonNode> matches = all.ofType(type).stream().filter(r -> filters.stream().allMatch(f -> f.test(r))).toList();
        List<JsonNode> page = matches.stream().skip(offset).limit(count).toList();
        List<JsonNode> included = new ArrayList<>();
        for (JsonNode r : page) {
            for (String i : include) {
                String[] parts = i.split(":");
                if (parts[0].equals(type)) {
                    String reference = r.path(parts[1] + "Reference").path("reference").asText("");
                    int slash = reference.indexOf('/');
                    if (slash > 0) {
                        all.find(reference.substring(0, slash), reference.substring(slash + 1)).ifPresent(x -> addOnce(included, x));
                    }
                }
            }
            if (!revinclude.isEmpty()) {
                String key = type + "/" + r.path("id").asText();
                for (JsonNode prov : all.ofType("Provenance")) {
                    for (JsonNode t : prov.path("target")) {
                        if (key.equals(t.path("reference").asText())) {
                            addOnce(included, prov);
                        }
                    }
                }
            }
        }
        return new Result(matches, page, offset, included);
    }

    private static void addOnce(List<JsonNode> list, JsonNode r) {
        if (!list.contains(r)) {
            list.add(r);
        }
    }

    private static Predicate<JsonNode> predicate(Param spec, String modifier, String alt) {
        return switch (spec.kind()) {
            case TOKEN -> tokenMatch(spec, alt);
            case REFERENCE -> referenceMatch(spec, alt);
            case DATE -> dateMatch(alt, r -> {
                List<Range> out = new ArrayList<>();
                for (String path : spec.paths()) {
                    nodes(r, path).forEach(n -> out.addAll(ranges(n)));
                }
                return out;
            });
            case STRING -> stringMatch(spec, modifier, alt);
        };
    }

    private static int number(List<String> values, String name, int max) {
        if (values.size() != 1) {
            throw new BadSearch(name + " may be given only once.");
        }
        try {
            int n = Integer.parseInt(values.get(0).trim());
            if (n < 0 || n > max) {
                throw new NumberFormatException();
            }
            return n;
        } catch (NumberFormatException e) {
            throw new BadSearch(name + " must be a whole number from 0 to " + (max == Integer.MAX_VALUE ? "a few million" : max) + ".");
        }
    }

    /** We only ever produce FHIR JSON; asking for anything else is refused rather than ignored. */
    private static void format(List<String> values) {
        for (String v : values) {
            if (!v.equals("json") && !v.equals("application/fhir+json") && !v.equals("application/json")) {
                throw new BadSearch("_format '" + v + "' is not supported; this server returns FHIR JSON only.");
            }
        }
    }

    /** Each repetition of a parameter must match (AND); within one, any comma-separated alternative may (OR). */
    private static void and(String name, List<String> values, java.util.function.Function<String, Predicate<JsonNode>> alt, List<Predicate<JsonNode>> out) {
        for (String value : values) {
            List<Predicate<JsonNode>> alternatives = Arrays.stream(value.split(",", -1)).map(String::trim).filter(a -> !a.isEmpty()).map(alt).toList();
            if (alternatives.isEmpty()) {
                throw new BadSearch("The search parameter '" + name + "' was given with no value.");
            }
            out.add(r -> alternatives.stream().anyMatch(p -> p.test(r)));
        }
    }

    // ------------------------------------------------------------------ element paths

    /** The nodes a path reaches. Arrays are walked; "name[x]" matches name plus a type ("onsetDateTime", "onsetPeriod"). */
    static List<JsonNode> nodes(JsonNode root, String path) {
        List<JsonNode> current = List.of(root);
        for (String step : path.split("\\.")) {
            List<JsonNode> next = new ArrayList<>();
            for (JsonNode n : current) {
                if (n.isArray()) {
                    n.forEach(x -> step(x, step, next));
                } else {
                    step(n, step, next);
                }
            }
            current = next;
        }
        List<JsonNode> flat = new ArrayList<>();
        for (JsonNode n : current) {
            if (n.isArray()) {
                n.forEach(flat::add);
            } else {
                flat.add(n);
            }
        }
        return flat;
    }

    private static void step(JsonNode n, String step, List<JsonNode> out) {
        if (!n.isObject()) {
            return;
        }
        if (step.endsWith("[x]")) {
            String prefix = step.substring(0, step.length() - 3);
            n.fields().forEachRemaining(e -> {
                String k = e.getKey();
                if (k.length() > prefix.length() && k.startsWith(prefix) && Character.isUpperCase(k.charAt(prefix.length()))) {
                    out.add(e.getValue());
                }
            });
        } else if (n.has(step)) {
            out.add(n.get(step));
        }
    }

    // ------------------------------------------------------------------ token, reference, string

    /** "system|code", "|code", "system|" or "code", on a code, a Coding, a CodeableConcept or an Identifier. */
    private static Predicate<JsonNode> tokenMatch(Param spec, String token) {
        int bar = token.indexOf('|');
        String system = bar < 0 ? null : token.substring(0, bar);
        String code = bar < 0 ? token : token.substring(bar + 1);
        return r -> {
            for (String path : spec.paths()) {
                for (JsonNode n : nodes(r, path)) {
                    if (tokenNode(n, system, code)) {
                        return true;
                    }
                }
            }
            return false;
        };
    }

    private static boolean tokenNode(JsonNode n, String system, String code) {
        if (n.isTextual() || n.isBoolean()) {
            return (system == null || system.isEmpty()) && (code.isEmpty() || code.equals(n.asText()));
        }
        if (!n.isObject()) {
            return false;
        }
        if (n.has("coding")) {
            for (JsonNode c : n.get("coding")) {
                if (tokenNode(c, system, code)) {
                    return true;
                }
            }
            return false;
        }
        String value = n.has("value") ? n.path("value").asText() : n.path("code").asText();
        boolean systemOk = system == null || (system.isEmpty() ? !n.has("system") : system.equals(n.path("system").asText()));
        boolean valueOk = code.isEmpty() || code.equals(value);
        return systemOk && valueOk && (n.has("value") || n.has("code"));
    }

    /** "Type/id", "id" or "https://host/base/Type/id" all name the same resource; a bare id matches any type. */
    private static Predicate<JsonNode> referenceMatch(Param spec, String wanted) {
        String[] w = split(wanted);
        return r -> {
            for (String path : spec.paths()) {
                for (JsonNode n : nodes(r, path)) {
                    String[] have = split(n.path("reference").asText(""));
                    if (!have[1].isEmpty() && have[1].equals(w[1]) && (w[0].isEmpty() || w[0].equals(have[0]))) {
                        return true;
                    }
                }
            }
            return false;
        };
    }

    private static String[] split(String ref) {
        String[] parts = ref.split("/");
        if (parts.length >= 2) {
            return new String[] {parts[parts.length - 2], parts[parts.length - 1]};
        }
        return new String[] {"", parts[0]};
    }

    /** A string search starts-with, ignoring case and accents' absence; ":exact" is the whole value, case-sensitive; ":contains" is anywhere. */
    private static Predicate<JsonNode> stringMatch(Param spec, String modifier, String wanted) {
        String w = wanted.toLowerCase(Locale.ROOT);
        return r -> {
            for (String path : spec.paths()) {
                for (JsonNode n : nodes(r, path)) {
                    List<String> leaves = new ArrayList<>();
                    leaves(n, leaves);
                    for (String s : leaves) {
                        boolean hit = "exact".equals(modifier) ? s.equals(wanted)
                                : "contains".equals(modifier) ? s.toLowerCase(Locale.ROOT).contains(w) : s.toLowerCase(Locale.ROOT).startsWith(w);
                        if (hit) {
                            return true;
                        }
                    }
                }
            }
            return false;
        };
    }

    private static void leaves(JsonNode n, List<String> out) {
        if (n.isTextual()) {
            out.add(n.asText());
        } else if (n.isContainerNode()) {
            n.forEach(x -> leaves(x, out));
        }
    }

    // ------------------------------------------------------------------ dates

    /** A span of time, start inclusive and end exclusive. An open end is Instant.MAX. */
    record Range(Instant start, Instant end) {
    }

    private static Predicate<JsonNode> dateMatch(String token, java.util.function.Function<JsonNode, List<Range>> targets) {
        String prefix = "eq";
        String value = token;
        if (token.length() > 2 && Character.isLetter(token.charAt(0)) && Character.isLetter(token.charAt(1))) {
            prefix = token.substring(0, 2);
            value = token.substring(2);
        }
        if (!Set.of("eq", "gt", "ge", "lt", "le").contains(prefix)) {
            throw new BadSearch("The date prefix '" + prefix + "' is not supported. Supported: eq, gt, ge, lt, le.");
        }
        Range p = parseDate(value);
        String op = prefix;
        return r -> targets.apply(r).stream().anyMatch(t -> {
            boolean eq = !t.start().isBefore(p.start()) && !t.end().isAfter(p.end());
            boolean gt = t.end().isAfter(p.end());
            boolean lt = t.start().isBefore(p.start());
            return switch (op) {
                case "eq" -> eq;
                case "gt" -> gt;
                case "ge" -> gt || eq;
                case "lt" -> lt;
                default -> lt || eq; // le
            };
        });
    }

    /** The span a search value stands for: "2026" is the whole year, "2026-07" the month, "2026-07-22" the day, a dateTime the second. */
    static Range parseDate(String v) {
        try {
            if (v.matches("\\d{4}")) {
                LocalDate d = LocalDate.of(Integer.parseInt(v), 1, 1);
                return new Range(day(d), day(d.plusYears(1)));
            }
            if (v.matches("\\d{4}-\\d{2}")) {
                YearMonth m = YearMonth.parse(v);
                return new Range(day(m.atDay(1)), day(m.plusMonths(1).atDay(1)));
            }
            if (v.matches("\\d{4}-\\d{2}-\\d{2}")) {
                LocalDate d = LocalDate.parse(v);
                return new Range(day(d), day(d.plusDays(1)));
            }
            Instant t = OffsetDateTime.parse(v).toInstant();
            return new Range(t, t.plusSeconds(1));
        } catch (DateTimeParseException | NumberFormatException e) {
            throw new BadSearch("'" + v + "' is not a valid date. Use yyyy, yyyy-MM, yyyy-MM-dd, or a dateTime with a time zone.");
        }
    }

    private static Instant day(LocalDate d) {
        return d.atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    /** The spans a resource value stands for: a date, a dateTime or instant, or a Period (open at a missing end). */
    private static List<Range> ranges(JsonNode n) {
        if (n.isMissingNode() || n.isNull()) {
            return List.of();
        }
        if (n.isObject()) {
            if (!n.has("start") && !n.has("end")) {
                return List.of();
            }
            Instant s = n.has("start") ? parseDate(n.get("start").asText()).start() : Instant.MIN;
            Instant e = n.has("end") ? parseDate(n.get("end").asText()).end() : Instant.MAX;
            return List.of(new Range(s, e));
        }
        return List.of(parseDate(n.asText()));
    }
}

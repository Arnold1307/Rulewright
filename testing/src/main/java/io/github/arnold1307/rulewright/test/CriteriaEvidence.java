package io.github.arnold1307.rulewright.test;

import io.github.arnold1307.rulewright.*;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Says for each acceptance criterion whether its rules held, as JUnit XML that other tools already read.
 * Passed only if the whole contract test passed. After a failure, the violated rule fails and the others count as
 * skipped, because the check stopped there.
 */
final class CriteriaEvidence {
    private CriteriaEvidence() {}

    private record Entry(Method method, String id, String text, String[] criteria) {}

    static String of(Class<?> contract, List<Method> methods, Method violated, Throwable violation, AssertionError failure) {
        List<Entry> entries = new ArrayList<>();
        for (Method m : methods) {
            for (ThrowsWhen w : m.getAnnotationsByType(ThrowsWhen.class))
                if (w.criteria().length > 0) entries.add(new Entry(m, w.id(), w.text(), w.criteria()));
            for (Rule r : m.getAnnotationsByType(Rule.class))
                if (r.criteria().length > 0) entries.add(new Entry(m, r.id(), r.text(), r.criteria()));
        }
        if (entries.isEmpty()) return "";
        Set<String> responsible = violated == null ? Set.of() : responsible(violated, violation);
        int failed = 0, skipped = 0;
        var cases = new StringBuilder();
        for (Entry e : entries) {
            cases.append("  <testcase classname=\"").append(escape(contract.getName())).append("\" name=\"")
                    .append(escape(String.join(" ", e.criteria()) + " " + e.id() + " " + e.text())).append("\"");
            if (failure == null) {
                cases.append("/>\n");
            } else if (e.method().equals(violated) && (responsible.isEmpty() || responsible.contains(e.id()))) {
                failed++;
                cases.append("><failure message=\"").append(escape(failure.getMessage())).append("\"/></testcase>\n");
            } else {
                skipped++;
                cases.append("><skipped message=\"Not proven, the contract test failed: ").append(escape(failure.getMessage())).append("\"/></testcase>\n");
            }
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<testsuite name=\"" + escape(contract.getName()) + "\" tests=\"" + entries.size()
                + "\" failures=\"" + failed + "\" errors=\"0\" skipped=\"" + skipped + "\">\n" + cases + "</testsuite>\n";
    }

    /** Ids of the rules the violation names; empty if it cannot be attributed, then the whole method counts as violated. */
    private static Set<String> responsible(Method m, Throwable violation) {
        Set<String> ids = new HashSet<>();
        if (!(violation instanceof ContractViolation v)) return ids;
        for (Rule r : m.getAnnotationsByType(Rule.class)) if (v.condition().startsWith(r.id() + " \"")) ids.add(r.id());
        for (ThrowsWhen w : m.getAnnotationsByType(ThrowsWhen.class))
            if (v.condition().startsWith(w.id() + " \"") || v.kind() == ContractViolation.Kind.ERROR_CASE && w.exception().isInstance(v.getCause())
                    && v.condition().contains("although no error case applies")) ids.add(w.id());
        return ids;
    }

    private static String escape(String s) {
        var b = new StringBuilder();
        s.codePoints().forEach(c -> {
            switch (c) {
                case '&' -> b.append("&amp;");
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '"' -> b.append("&quot;");
                case '\n' -> b.append("&#10;");
                default -> b.appendCodePoint(c == '\t' || c >= 0x20 && c <= 0xFFFD && !(c >= 0xD800 && c <= 0xDFFF) || c > 0xFFFF ? c : '?');
            }
        });
        return b.toString();
    }
}

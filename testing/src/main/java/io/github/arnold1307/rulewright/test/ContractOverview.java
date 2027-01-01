package io.github.arnold1307.rulewright.test;

import io.github.arnold1307.rulewright.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.core.DefaultParameterNameDiscoverer;

/** The whole contract in one place, exactly as it is checked. Also serves as the approved version. */
public final class ContractOverview {
    private ContractOverview() {}

    public static String of(Class<?> contract) {
        var b = new StringBuilder("# Contract " + contract.getSimpleName() + "\n");
        Invariant inv = contract.getAnnotation(Invariant.class);
        if (inv != null) {
            b.append("\nAlways holds:\n\n");
            for (String x : inv.value()) b.append("- `").append(x).append("`\n");
        }
        Arrays.stream(contract.getMethods()).filter(m -> !Modifier.isStatic(m.getModifiers()) && !m.isBridge() && m.getDeclaringClass() != Object.class)
                .sorted(Comparator.comparing(Method::getName).thenComparing(Method::toString)).forEach(m -> method(b, m));
        return b.toString();
    }

    private static void method(StringBuilder b, Method m) {
        String[] names = new DefaultParameterNameDiscoverer().getParameterNames(m);
        List<String> ps = new ArrayList<>();
        for (int i = 0; i < m.getParameterCount(); i++)
            ps.add(m.getParameterTypes()[i].getSimpleName() + " " + (names == null ? "p" + i : names[i]));
        b.append("\n## ").append(m.getName()).append("(").append(String.join(", ", ps)).append("): ")
                .append(m.getReturnType().getSimpleName()).append("\n\n");
        int before = b.length();
        Requires req = m.getAnnotation(Requires.class);
        if (req != null) for (String x : req.value()) b.append("- Requires: `").append(x).append("`\n");
        for (ThrowsWhen w : m.getAnnotationsByType(ThrowsWhen.class))
            b.append("- ").append(w.id()).append(proves(w.criteria())).append(" ").append(w.text()).append(": `").append(w.exception().getSimpleName())
                    .append("` when `").append(w.when()).append("`\n");
        for (Rule r : m.getAnnotationsByType(Rule.class))
            b.append("- ").append(r.id()).append(proves(r.criteria())).append(" ").append(r.text()).append(": `").append(withOldValues(r.holds(), r.old())).append("`\n");
        Ensures e = m.getAnnotation(Ensures.class);
        if (e != null) for (String x : e.value()) b.append("- Ensures: `").append(withOldValues(x, e.old())).append("`\n");
        Modifies a = m.getAnnotation(Modifies.class);
        if (a != null) b.append(a.value().length == 0 ? "- Changes no table\n" : "- Changes at most the tables: " + String.join(", ", a.value()) + "\n");
        if (b.length() == before) b.append("- No contract of its own\n");
    }

    private static String proves(String[] criteria) {
        return criteria.length == 0 ? "" : " [" + String.join(", ", criteria) + "]";
    }

    private static String withOldValues(String x, String[] old) {
        for (int i = 0; i < old.length; i++) x = x.replace("#old[" + i + "]", "old(" + old[i] + ")");
        return x;
    }

    /** Compares with the approved version. {@code -Drulewright.approve=true} rewrites it. */
    static void verifyApproval(Class<?> contract, Path directory) {
        Path file = directory.resolve(contract.getSimpleName() + ".md");
        String current = of(contract);
        try {
            if (Boolean.getBoolean("rulewright.approve")) {
                Files.createDirectories(directory);
                Files.writeString(file, current);
                return;
            }
            if (!Files.exists(file)) throw new AssertionError("Contract " + contract.getSimpleName() + " is not approved (" + file
                    + " is missing). A human approves it with: mvn test -Drulewright.approve=true");
            List<String> baseline = Files.readString(file).lines().toList(), candidate = current.lines().toList();
            if (baseline.equals(candidate)) return;
            throw new AssertionError("Contract " + contract.getSimpleName() + " differs from the approved version.\nRemoved:\n"
                    + difference(baseline, candidate) + "\nAdded:\n" + difference(candidate, baseline)
                    + "\nIf this is intended, a human approves it again: mvn test -Drulewright.approve=true");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String difference(List<String> a, List<String> b) {
        String s = a.stream().filter(z -> !b.contains(z)).collect(Collectors.joining("\n"));
        return s.isEmpty() ? "(nothing)" : s;
    }
}

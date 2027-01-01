package io.github.arnold1307.rulewright;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/** Available in every contract expression, for example {@code #sum(#result) == #amount}. */
public final class ContractFunctions {
    private ContractFunctions() {}

    static final Map<String, Method> ALL = Arrays.stream(ContractFunctions.class.getDeclaredMethods())
            .filter(m -> java.lang.reflect.Modifier.isPublic(m.getModifiers()))
            .collect(Collectors.toUnmodifiableMap(Method::getName, m -> m));

    /** Exact sum; 0 for an empty collection. */
    public static BigDecimal sum(Collection<?> values) {
        return values.stream().map(w -> new BigDecimal(w.toString())).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    public static Object min(Collection<?> values) { return Collections.min(comparable(values)); }
    public static Object max(Collection<?> values) { return Collections.max(comparable(values)); }
    public static boolean unique(Collection<?> values) { return new HashSet<>(values).size() == values.size(); }
    public static boolean ascending(Collection<?> values) {
        var l = comparable(values);
        for (int i = 1; i < l.size(); i++) if (l.get(i - 1).compareTo(l.get(i)) > 0) return false;
        return true;
    }
    /** Same elements with the same counts, in any order. */
    public static boolean sameElements(Collection<?> a, Collection<?> b) { return count(a).equals(count(b)); }

    private static Map<Object, Long> count(Collection<?> c) {
        Map<Object, Long> m = new HashMap<>();
        for (Object o : c) m.merge(o, 1L, Long::sum);
        return m;
    }
    @SuppressWarnings("unchecked")
    private static List<Comparable<Object>> comparable(Collection<?> c) {
        List<Comparable<Object>> l = new ArrayList<>();
        for (Object o : c) l.add((Comparable<Object>) o);
        return l;
    }
}

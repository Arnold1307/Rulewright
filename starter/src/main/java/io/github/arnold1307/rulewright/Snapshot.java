package io.github.arnold1307.rulewright;

import java.lang.reflect.*;
import java.math.*;
import java.util.*;

/** Captures values so that the method cannot change them afterwards. */
final class Snapshot {
    private Snapshot() {}

    /** For #old: unknown mutable objects are rejected, otherwise they would be compared with themselves. */
    static Object strict(Object w, String expression) {
        Object k = copy(w);
        if (!immutable(k)) throw new IllegalStateException("Old value \"" + expression + "\" of type " + w.getClass().getName()
                + " is mutable and could be compared with itself; capture single fields instead, e.g. " + expression + ".field");
        return k;
    }

    /** For arguments: copy collections, leave everything else as is. */
    static Object[] arguments(Object[] args) { return Arrays.stream(args).map(Snapshot::copy).toArray(); }

    private static Object copy(Object w) {
        if (w instanceof List<?> l) return new ArrayList<>(l);
        if (w instanceof Set<?> s) return new LinkedHashSet<>(s);
        if (w instanceof Map<?, ?> m) return new LinkedHashMap<>(m);
        if (w instanceof Collection<?> c) return new ArrayList<>(c);
        if (w != null && w.getClass().isArray()) {
            Object k = Array.newInstance(w.getClass().getComponentType(), Array.getLength(w));
            System.arraycopy(w, 0, k, 0, Array.getLength(w));
            return k;
        }
        return w;
    }

    private static boolean immutable(Object w) {
        if (w == null || w instanceof String || w instanceof Boolean || w instanceof Character || w instanceof Enum<?> || w instanceof UUID
                || w instanceof Class<?> || w instanceof BigDecimal || w instanceof BigInteger
                || w instanceof Number && w.getClass().getName().startsWith("java.lang.")
                || w.getClass().getName().startsWith("java.time.")) return true;
        if (w instanceof Optional<?> o) return o.isEmpty() || immutable(o.get());
        if (w instanceof Collection<?> c) return c.stream().allMatch(Snapshot::element);
        if (w instanceof Map<?, ?> m) return m.keySet().stream().allMatch(Snapshot::element) && m.values().stream().allMatch(Snapshot::element);
        if (w.getClass().isArray()) return w.getClass().getComponentType().isPrimitive() || Arrays.stream((Object[]) w).allMatch(Snapshot::element);
        return w instanceof Record && element(w);
    }

    /** Nothing is copied inside collections and records, so nested collections are not accepted there. */
    private static boolean element(Object w) {
        if (w instanceof Collection<?> || w instanceof Map<?, ?> || w != null && w.getClass().isArray()) return false;
        if (!(w instanceof Record)) return immutable(w);
        for (RecordComponent c : w.getClass().getRecordComponents()) {
            try {
                Method m = c.getAccessor();
                m.setAccessible(true);
                if (!element(m.invoke(w))) return false;
            } catch (ReflectiveOperationException e) { return false; }
        }
        return true;
    }
}

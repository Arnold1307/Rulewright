package io.github.arnold1307.rulewright.test;

import java.lang.reflect.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import org.springframework.core.ResolvableType;
import org.springframework.util.ClassUtils;

/** Generates test values per type. Custom values take precedence over the built-in ones. */
class Generators {
    private final Map<Class<?>, Function<Random, ?>> custom = new HashMap<>();

    private List<Long> boundaries = List.of(0L, 1L, -1L);

    /** Numbers from the contract and their neighbours: that is where most boundary bugs sit. */
    void addBoundariesFrom(String contract) {
        var s = new TreeSet<>(boundaries);
        java.util.regex.Pattern.compile("\\b\\d{1,9}\\b").matcher(contract).results().map(x -> Long.parseLong(x.group()))
                .forEach(z -> s.addAll(List.of(z - 1, z, z + 1, -z)));
        boundaries = List.copyOf(s);
    }
    private long integral(Random r) { return r.nextInt(5) == 0 ? boundaries.get(r.nextInt(boundaries.size())) : r.nextInt(-10, 121); }

    // long and Long count as the same type.
    void set(Class<?> type, Function<Random, ?> g) { custom.put(ClassUtils.resolvePrimitiveIfNecessary(type), g); }
    boolean isCustom(Class<?> type) { return custom.containsKey(ClassUtils.resolvePrimitiveIfNecessary(type)); }

    Object generate(ResolvableType type, Random r) {
        Class<?> k = type.resolve();
        if (k == null) throw unknown(type);
        if (isCustom(k)) return custom.get(ClassUtils.resolvePrimitiveIfNecessary(k)).apply(r);
        if (k == int.class || k == Integer.class) return (int) integral(r);
        if (k == long.class || k == Long.class) return integral(r);
        if (k == double.class || k == Double.class) return r.nextInt(-1000, 12_001) / 100.0;
        if (k == BigDecimal.class) return r.nextInt(5) == 0 ? BigDecimal.valueOf(integral(r)) : BigDecimal.valueOf(r.nextInt(-1000, 12_001), 2);
        if (k == boolean.class || k == Boolean.class) return r.nextBoolean();
        if (k == LocalDate.class) return LocalDate.of(2024, 1, 1).plusDays(r.nextInt(1500));
        if (k == UUID.class) return new UUID(r.nextLong(), r.nextLong());
        if (k == String.class) {
            var s = new StringBuilder();
            for (int n = r.nextInt(9); n > 0; n--) s.append("abcXYZ019 äß-".charAt(r.nextInt(13)));
            return s.toString();
        }
        if (k.isEnum()) return k.getEnumConstants()[r.nextInt(k.getEnumConstants().length)];
        if (k == List.class && type.hasGenerics()) {
            var l = new ArrayList<>();
            for (int n = r.nextInt(5); n > 0; n--) l.add(generate(type.getGeneric(0), r));
            return l;
        }
        if (k.isRecord()) return generateRecord(type, k, r);
        throw unknown(type);
    }

    /** Simpler values of the same kind, simplest first. */
    List<Object> simpler(Object w, Class<?> type) {
        List<Object> l = new ArrayList<>();
        if (w == null || type != null && isCustom(type)) return l;
        if (w instanceof Integer || w instanceof Long) {
            long z = ((Number) w).longValue();
            for (long k : new long[] {0, z / 2, z - Long.signum(z)}) if (k != z) l.add(w instanceof Integer ? (Object) (int) k : (Object) k);
        } else if (w instanceof BigDecimal d) {
            BigDecimal integral = d.setScale(0, java.math.RoundingMode.DOWN), step = BigDecimal.ONE.movePointLeft(Math.max(0, d.scale()));
            for (BigDecimal k : List.of(BigDecimal.ZERO, integral, d.divide(BigDecimal.valueOf(2)).setScale(d.scale(), java.math.RoundingMode.DOWN),
                    d.subtract(step.multiply(BigDecimal.valueOf(d.signum()))))) if (k.abs().compareTo(d.abs()) < 0) l.add(k);
        } else if (w instanceof String s && !s.isEmpty()) {
            l.addAll(new LinkedHashSet<>(List.of("", s.substring(0, s.length() / 2), s.substring(1), s.substring(0, s.length() - 1))));
        } else if (w instanceof List<?> a && !a.isEmpty()) {
            l.add(new ArrayList<>());
            for (int i = 0; i < a.size(); i++) { var k = new ArrayList<Object>(a); k.remove(i); l.add(k); }
            for (int i = 0; i < a.size(); i++)
                for (Object e : simpler(a.get(i), a.get(i) == null ? null : a.get(i).getClass())) { var k = new ArrayList<Object>(a); k.set(i, e); l.add(k); }
        } else if (w instanceof Record) {
            var divide = w.getClass().getRecordComponents();
            try {
                Object[] values = new Object[divide.length];
                for (int i = 0; i < divide.length; i++) { divide[i].getAccessor().setAccessible(true); values[i] = divide[i].getAccessor().invoke(w); }
                var c = w.getClass().getDeclaredConstructor(Arrays.stream(divide).map(RecordComponent::getType).toArray(Class[]::new));
                c.setAccessible(true);
                for (int i = 0; i < divide.length; i++)
                    for (Object e : simpler(values[i], divide[i].getType())) {
                        Object[] candidate = values.clone();
                        candidate[i] = e;
                        try { l.add(c.newInstance(candidate)); } catch (InvocationTargetException invalid) { /* the record rejects this value */ }
                    }
            } catch (ReflectiveOperationException e) { return List.of(); }
        }
        return l;
    }

    private Object generateRecord(ResolvableType type, Class<?> k, Random r) {
        var divide = k.getRecordComponents();
        try {
            var c = k.getDeclaredConstructor(Arrays.stream(divide).map(RecordComponent::getType).toArray(Class[]::new));
            c.setAccessible(true);
            return c.newInstance(Arrays.stream(divide).map(t -> generate(ResolvableType.forType(t.getGenericType(), type), r)).toArray());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot generate " + k.getName() + "; provide values with .with(...)", e);
        }
    }

    private static IllegalStateException unknown(ResolvableType t) {
        return new IllegalStateException("No generator for " + t + "; provide values with .with(...)");
    }
}

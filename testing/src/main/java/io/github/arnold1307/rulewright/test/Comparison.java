package io.github.arnold1307.rulewright.test;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.IntStream;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.ResolvableType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Compares two implementations of the same interface using the same generated inputs. Needs no contract.
 * Compared are the return value (equals), the exception type and afterwards all queries without parameters.
 */
public final class Comparison<T> {
    private final Class<T> type;
    private final Supplier<? extends T> baseline, candidate;
    private final Generators generators = new Generators();
    private Consumer<Runnable> environment = Runnable::run;
    private int tries = 1_000;
    private long seed = 42;

    private Comparison(Class<T> type, Supplier<? extends T> baseline, Supplier<? extends T> candidate) {
        this.type = type; this.baseline = baseline; this.candidate = candidate;
    }

    public static <T> Comparison<T> of(Class<T> type, Supplier<? extends T> baseline, Supplier<? extends T> candidate) {
        return new Comparison<>(type, baseline, candidate);
    }

    @SafeVarargs
    public final <V> Comparison<T> with(Class<V> t, V... values) { return withValues(t, values); }

    Comparison<T> withValues(Class<?> t, Object[] values) {
        Object[] copy = values.clone();
        generators.set(t, r -> copy[r.nextInt(copy.length)]);
        return this;
    }

    public Comparison<T> withRollback(PlatformTransactionManager tm) {
        var tx = new TransactionTemplate(tm);
        environment = r -> tx.executeWithoutResult(s -> { s.setRollbackOnly(); r.run(); });
        return this;
    }

    public Comparison<T> tries(int n) { tries = n; return this; }
    public Comparison<T> seed(long s) { seed = s; return this; }

    /** Fails on the first difference. Returns the number of compared calls. */
    public int verify() {
        var methods = Arrays.stream(type.getMethods()).filter(m -> Modifier.isAbstract(m.getModifiers()))
                .sorted(Comparator.comparing(Method::toString)).toList();
        if (methods.isEmpty()) throw new AssertionError(type.getSimpleName() + " has no methods to compare");
        methods.forEach(m -> m.setAccessible(true));
        int n = 0;
        // Adjacent seeds give java.util.Random similar first values, so each attempt uses a drawn seed.
        Random seeds = new Random(seed);
        for (Method m : methods)
            for (int i = 0; i < (m.getParameterCount() == 0 ? 1 : tries); i++, n++) {
                long s = seeds.nextLong();
                List<Object> a = observe(baseline, m, s, methods), b = observe(candidate, m, s, methods);
                if (!Objects.deepEquals(a.toArray(), b.toArray()))
                    throw new AssertionError("Difference in " + m.getName() + Arrays.toString(arguments(baseline.get(), m, s))
                            + ": baseline " + a + ", candidate " + b);
            }
        return n;
    }

    private Object[] arguments(Object target, Method m, long s) {
        Random r = new Random(s);
        return IntStream.range(0, m.getParameterCount())
                .mapToObj(i -> generators.generate(ResolvableType.forMethodParameter(m, i, AopUtils.getTargetClass(target)), r)).toArray();
    }

    private List<Object> observe(Supplier<? extends T> source, Method m, long s, List<Method> methods) {
        List<Object> seen = new ArrayList<>();
        environment.accept(() -> {
            T target = source.get();
            seen.add(call(target, m, arguments(target, m, s)));
            for (Method q : methods)
                if (q.getParameterCount() == 0 && q.getReturnType() != void.class) seen.add(q.getName() + "=" + call(target, q));
        });
        return seen;
    }

    private static Object call(Object target, Method m, Object... args) {
        try { return m.invoke(target, args); }
        catch (InvocationTargetException e) { return "throws " + e.getCause().getClass().getName(); }
        catch (IllegalAccessException e) { throw new IllegalStateException(e); }
    }
}

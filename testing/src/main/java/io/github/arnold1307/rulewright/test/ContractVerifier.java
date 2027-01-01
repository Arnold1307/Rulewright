package io.github.arnold1307.rulewright.test;

import io.github.arnold1307.rulewright.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.ResolvableType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Checks an implementation against the contract of its interface using generated inputs. */
public final class ContractVerifier<T> {
    private record Finding(Object[] args, Throwable error) {}
    /** Avoids a direct reference to spring-jdbc, which is optional. */
    private interface Watcher {
        Object before();
        Set<String> changed(Object before, String[] allowed);
    }

    private final Class<T> contract;
    private final Supplier<? extends T> source;
    private final ContractAdvisor advisor;
    private final Generators generators;
    private Consumer<Runnable> environment = Runnable::run;
    private int tries = 1_000, minimum = 50, timeout = 10;
    private Watcher watcher;
    private Runnable flushPending = () -> {};
    private TimeLimit limit;
    private long seed = 42;
    private final Map<Method, Integer> validInputs = new LinkedHashMap<>();
    private final Map<ThrowsWhen, Integer> hits = new HashMap<>();
    private final Map<Method, Integer> errorInputs = new HashMap<>();
    private Method violated;
    private Throwable violation;

    private ContractVerifier(Class<T> contract, Supplier<? extends T> source, ContractAdvisor advisor, Generators generators) {
        this.contract = contract; this.source = source; this.advisor = advisor; this.generators = generators;
        generators.addBoundariesFrom(ContractOverview.of(contract));
        List<String> problems = ContractAnalysis.problems(contract);
        if (!problems.isEmpty())
            throw new AssertionError("Contract " + contract.getSimpleName() + " is misleading:\n- " + String.join("\n- ", problems));
    }

    /** For classes without a Spring context: every attempt gets a new instance. */
    public static <T> ContractVerifier<T> of(Class<T> contract, Supplier<? extends T> candidate) {
        var advisor = new ContractAdvisor();
        return new ContractVerifier<>(contract, () -> contract.cast(proxy(candidate.get(), advisor).getProxy()), advisor, new Generators());
    }

    private static ProxyFactory proxy(Object target, ContractAdvisor advisor) {
        var f = new ProxyFactory(target);
        f.addAdvisor(advisor);
        return f;
    }

    /** For the real Spring bean. If it has state, add {@link #withRollback}. */
    public static <T> ContractVerifier<T> ofBean(Class<T> contract, T bean) {
        var advisor = !(bean instanceof Advised a) ? null : (ContractAdvisor) Arrays.stream(a.getAdvisors())
                .filter(x -> x instanceof ContractAdvisor v && v.mode() == Mode.THROW).findFirst().orElse(null);
        if (advisor == null)
            throw new AssertionError("Contract checking is not active on this bean (starter on the classpath? rulewright.enabled? rulewright.mode=throw?)");
        return new ContractVerifier<>(contract, () -> bean, advisor, new Generators());
    }

    /** Fixed set of values for a type. */
    @SafeVarargs
    public final <V> ContractVerifier<T> with(Class<V> type, V... values) {
        return withValues(type, values);
    }

    ContractVerifier<T> withValues(Class<?> type, Object[] values) {
        Object[] copy = values.clone();
        generators.set(type, r -> copy[r.nextInt(copy.length)]);
        return this;
    }

    public <V> ContractVerifier<T> withGenerator(Class<V> type, Function<Random, V> g) { generators.set(type, g); return this; }

    /** Rolls the database back after every attempt. */
    public ContractVerifier<T> withRollback(PlatformTransactionManager tm) {
        var tx = new TransactionTemplate(tm);
        environment = r -> tx.executeWithoutResult(s -> {
            s.setRollbackOnly();
            // Only writing reveals violated constraints; the rollback would hide them otherwise.
            flushPending = s::flush;
            r.run();
        });
        return this;
    }

    /** Required for {@link Modifies}. */
    public ContractVerifier<T> withDatabase(DataSource ds) {
        var t = new TableWatcher(ds);
        watcher = new Watcher() {
            @Override public Object before() { return t.contents(); }
            @Override @SuppressWarnings("unchecked") public Set<String> changed(Object before, String[] allowed) {
                return TableWatcher.changed((Map<String, List<String>>) before, t.contents(), allowed);
            }
        };
        return this;
    }

    /** Maximum duration of one call; 0 disables it and runs everything on the test's own thread. */
    public ContractVerifier<T> timeoutSeconds(int s) { timeout = s; return this; }

    public ContractVerifier<T> tries(int n) { tries = n; return this; }
    public ContractVerifier<T> seed(long s) { seed = s; return this; }
    /** At least this many inputs per method must satisfy the precondition, otherwise the test is inconclusive. */
    public ContractVerifier<T> minValid(int n) { minimum = n; return this; }

    /** Fails if a method violates its contract. */
    public void verify() {
        for (Method m : methods()) {
            Finding f = search(m);
            if (f == null) continue;
            violated = m;
            violation = f.error();
            throw new AssertionError("Contract violated: " + describe(m, f), f.error());
        }
    }

    /**
     * Checks the contract itself: replaces each method with useless or wrong versions and fails if one of them
     * satisfies the contract. Justified exceptions as "method:SABOTAGE".
     */
    public List<String> verifyStrength(String... allowed) {
        List<String> rejected = new ArrayList<>(), accepted = new ArrayList<>();
        Set<String> exceptions = new HashSet<>(List.of(allowed));
        for (Method m : methods())
            for (Sabotage s : Sabotage.values()) {
                String name = m.getName() + ":" + s;
                if (!s.passtZu(m) || exceptions.contains(name)) continue;
                var p = new ContractVerifier<>(contract, () -> {
                    var f = proxy(Objects.requireNonNull(AopProxyUtils.getSingletonTarget(source.get())), advisor);
                    f.addAdvice(s.forMethod(m, advisor.interceptor()));
                    return contract.cast(f.getProxy());
                }, advisor, generators);
                p.inherit(this); p.tries = tries; p.minimum = minimum; p.seed = seed;
                (p.search(m) == null ? accepted : rejected).add(name);
            }
        if (!accepted.isEmpty())
            throw new AssertionError("Contract " + contract.getSimpleName() + " is too weak. It also accepts: " + String.join(", ", accepted)
                    + ". Add a rule or explicitly allow the exception.");
        return rejected;
    }

    private void inherit(ContractVerifier<T> p) {
        environment = r -> p.environment.accept(() -> { flushPending = p.flushPending; r.run(); });
        watcher = p.watcher; timeout = p.timeout;
    }

    /** Hints for the report that do not fail the test. */
    public List<String> hints() {
        Class<?> k = AopUtils.getTargetClass(source.get());
        List<String> l = new ArrayList<>();
        for (String s : InternalCalls.in(k, methods()))
            l.add(s + " within the same class; this internal call is not checked against the contract");
        return l;
    }

    /** For negative examples: fails if the contract accepts this wrong implementation. */
    public String expectViolation() {
        for (Method m : methods()) {
            Finding f = search(m);
            if (f != null && f.error() instanceof ContractViolation) return describe(m, f);
            if (f != null) throw new AssertionError("Failure, but not a contract violation: " + describe(m, f), f.error());
        }
        throw new AssertionError("Contract " + contract.getSimpleName() + " is too weak: it accepts a wrong implementation");
    }

    private List<Method> methods() {
        var l = Arrays.stream(contract.getMethods())
                .filter(m -> ContractInterceptor.hasContract(m) && !Modifier.isStatic(m.getModifiers()))
                .sorted(Comparator.comparing(Method::toString)).toList();
        if (l.isEmpty()) throw new AssertionError(contract.getSimpleName() + " contains no contract");
        return l;
    }

    private Finding search(Method m) {
        try (var g = new TimeLimit(timeout)) {
            limit = g;
            return searchWithinLimit(m);
        }
    }

    private Finding searchWithinLimit(Method m) {
        m.setAccessible(true);
        Modifies modifies = m.getAnnotation(Modifies.class);
        if (modifies != null && watcher == null)
            throw new AssertionError("@Modifies on " + m.getName() + " needs a database (spring-jdbc and exactly one DataSource)");
        ResolvableType[] types = types(m);
        Random r = new Random(seed);
        int valid = 0;
        for (int i = 0; i < tries; i++) {
            Object[] args = Arrays.stream(types).map(t -> generators.generate(t, r)).toArray();
            Optional<Throwable> e = attempt(m, args);
            if (e == null) continue;
            valid++;
            validInputs.merge(m, 1, Integer::sum);
            if (e.isPresent()) return shrink(m, new Finding(args, e.get()));
        }
        if (valid < Math.min(minimum, tries))
            throw new AssertionError("Inconclusive: only " + valid + " of " + tries + " inputs for " + m.getName()
                    + " satisfy the precondition; provide suitable values with .with(...)");
        for (ThrowsWhen w : m.getAnnotationsByType(ThrowsWhen.class))
            if (!hits.containsKey(w))
                throw new AssertionError("Inconclusive: error case " + w.id() + " of " + m.getName()
                        + " never occurred in " + tries + " inputs; provide suitable values with .with(...)");
        return null;
    }

    /** Acceptance report of the last run in Markdown. */
    public String report() {
        var b = new StringBuilder("| Method | Id | Rule | Checked inputs |\n| --- | --- | --- | --- |\n");
        validInputs.forEach((m, n) -> {
            for (ThrowsWhen w : m.getAnnotationsByType(ThrowsWhen.class)) {
                int k = hits.getOrDefault(w, 0);
                row(b, m, w.id(), w.text() + " (" + w.exception().getSimpleName() + ")", k);
            }
            int normal = n - errorInputs.getOrDefault(m, 0);
            for (Rule g : m.getAnnotationsByType(Rule.class)) row(b, m, g.id(), g.text(), normal);
            Ensures e = m.getAnnotation(Ensures.class);
            if (e != null) for (String x : e.value()) row(b, m, "", "`" + x + "`", normal);
            Invariant i = m.getDeclaringClass().getAnnotation(Invariant.class);
            if (i != null) for (String x : i.value()) row(b, m, "", "Invariant `" + x + "`", normal);
        });
        return b.toString();
    }

    /** JUnit XML with one result per rule that names acceptance criteria; empty if none does. {@code failure} is null after success. */
    String evidence(AssertionError failure) {
        return CriteriaEvidence.of(contract, methods(), violated, violation, failure);
    }

    private static void row(StringBuilder b, Method m, String id, String text, int n) {
        b.append("| ").append(m.getName()).append(" | ").append(id).append(" | ")
                .append(text.replace("|", "\\|")).append(" | ").append(n).append(" |\n");
    }

    /** Parameter types; for generic interfaces resolved with the types of the implementation. */
    private ResolvableType[] types(Method m) {
        Class<?> target = AopUtils.getTargetClass(source.get());
        return IntStream.range(0, m.getParameterCount())
                .mapToObj(i -> ResolvableType.forMethodParameter(m, i, target)).toArray(ResolvableType[]::new);
    }

    /** null = invalid input, empty = contract kept, otherwise the failure. */
    private Optional<Throwable> attempt(Method m, Object[] args) {
        var result = new ArrayList<Optional<Throwable>>();
        try {
            limit.run(() -> environment.accept(() -> result.addAll(singleAttempt(m, args))));
        } catch (TimeLimit.Exceeded e) {
            return Optional.of(e);
        }
        return result.isEmpty() ? null : result.get(0);
    }

    private List<Optional<Throwable>> singleAttempt(Method m, Object[] args) {
        T target = source.get();
        if (!advisor.interceptor().valid(target, m, args)) return List.of();
        List<ThrowsWhen> cases = advisor.interceptor().errorCases(target, m, args);
        cases.forEach(w -> hits.merge(w, 1, Integer::sum));
        if (!cases.isEmpty()) errorInputs.merge(m, 1, Integer::sum);
        Modifies modifies = cases.isEmpty() ? m.getAnnotation(Modifies.class) : null;
        Object before = modifies == null ? null : watcher.before();
        try {
            Object e = m.invoke(target, args);
            if (e instanceof CompletionStage<?> stage) stage.toCompletableFuture().join();
            flushPending.run();
            Set<String> excess = modifies == null ? Set.of() : watcher.changed(before, modifies.value());
            return List.of(excess.isEmpty() ? Optional.empty() : Optional.of(new ContractViolation(ContractViolation.Kind.POSTCONDITION,
                    contract.getSimpleName() + "." + m.getName(), "changed tables that @Modifies does not list: " + String.join(", ", excess))));
        } catch (InvocationTargetException | CompletionException e) {
            Throwable t = e.getCause() == null ? e : e.getCause();
            return List.of(cases.stream().anyMatch(w -> w.exception().isInstance(t)) ? Optional.empty() : Optional.of(t));
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        } catch (RuntimeException e) {
            return List.of(Optional.of(e));
        }
    }

    /** Simplifies the arguments step by step as long as the same failure remains. */
    private Finding shrink(Method m, Finding f) {
        if (f.error() instanceof TimeLimit.Exceeded) return f;
        ResolvableType[] types = types(m);
        int rest = 1_000;
        boolean progress = true;
        while (progress) {
            progress = false;
            search:
            for (int i = 0; i < f.args().length; i++)
                for (Object k : generators.simpler(f.args()[i], types[i].resolve())) {
                    if (rest-- <= 0) return f;
                    Object[] args = f.args().clone();
                    args[i] = k;
                    Optional<Throwable> e = attempt(m, args);
                    if (e != null && e.isPresent() && same(e.get(), f.error())) {
                        f = new Finding(args, e.get());
                        progress = true;
                        break search;
                    }
                }
        }
        return f;
    }

    private static boolean same(Throwable a, Throwable b) {
        if (a instanceof ContractViolation x && b instanceof ContractViolation y)
            return x.kind() == y.kind() && x.condition().replaceAll(" \\[left:.*", "").equals(y.condition().replaceAll(" \\[left:.*", ""));
        return a.getClass() == b.getClass();
    }

    private String describe(Method m, Finding f) {
        return m.getName() + Arrays.toString(f.args()) + " -> " + f.error() + " (seed " + seed + ")";
    }
}

package io.github.arnold1307.rulewright;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.context.expression.BeanFactoryResolver;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.SpelNode;
import org.springframework.expression.spel.ast.*;
import org.springframework.expression.spel.standard.SpelExpression;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.util.ClassUtils;

/** Checks contracts around a method call. */
public class ContractInterceptor implements MethodInterceptor {
    private static final SpelExpressionParser PARSER = new SpelExpressionParser();
    private static final DefaultParameterNameDiscoverer NAMES = new DefaultParameterNameDiscoverer();
    private static final Map<String, Expression> EXPRESSIONS = new ConcurrentHashMap<>();

    private static final Logger LOG = LoggerFactory.getLogger(ContractInterceptor.class);

    private record Key(Method method, Class<?> target) {}
    private static final Map<Key, List<Method>> CONTRACTS = new ConcurrentHashMap<>();

    private final Mode mode;
    private BeanFactory beans;

    public ContractInterceptor() { this(Mode.THROW); }
    public ContractInterceptor(Mode mode) { this.mode = mode; }

    Mode mode() { return mode; }
    void setBeanFactory(BeanFactory f) { beans = f; }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Object target = invocation.getThis();
        Object[] args = invocation.getArguments();
        List<Method> contracts = contracts(invocation.getMethod(), AopUtils.getTargetClass(target));

        List<Runnable> afterwards = new ArrayList<>();
        Object[] result = new Object[1];
        // The contract sees the arguments as they were at the call, even if the method modifies a list.
        Object[] before = Snapshot.arguments(args);
        for (Method v : contracts) report(() -> {
            var ctx = context(target, v, before);
            Requires req = v.getAnnotation(Requires.class);
            if (req != null) for (String b : req.value()) verify(b, b, ctx, ContractViolation.Kind.PRECONDITION, v);

            Ensures ens = v.getAnnotation(Ensures.class);
            if (ens != null) {
                List<Object> oldValues = values(ens.old(), ctx);
                for (String b : ens.value()) afterwards.add(() -> after(b, b, ctx, oldValues, result[0], v));
            }
            for (Rule r : v.getAnnotationsByType(Rule.class)) {
                List<Object> oldValues = values(r.old(), ctx);
                afterwards.add(() -> after(r.holds(), name(r.id(), r.text(), r.holds()), ctx, oldValues, result[0], v));
            }
            Invariant inv = v.getDeclaringClass().getAnnotation(Invariant.class);
            if (inv != null) for (String b : inv.value())
                afterwards.add(() -> verify(b, b, ctx, ContractViolation.Kind.INVARIANT, v));
        });
        List<ThrowsWhen> expected = new ArrayList<>();
        report(() -> expected.addAll(errorCases(target, invocation.getMethod(), args)));

        try {
            result[0] = invocation.proceed();
        } catch (Throwable t) {
            report(() -> verifyException(t, expected, contracts));
            throw t;
        }
        // Asynchronous: the contract applies once the result is there, and #result is the completed value.
        if (result[0] instanceof CompletionStage<?> stage) return stage.handle((value, error) -> {
            if (error != null) {
                Throwable t = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                report(() -> verifyException(t, expected, contracts));
                throw error instanceof CompletionException c ? c : new CompletionException(error);
            }
            result[0] = value;
            if (expected.isEmpty()) afterwards.forEach(this::report);
            else report(() -> { throw missing(expected.get(0), contracts.get(0), null); });
            return (Object) value;
        });
        if (expected.isEmpty()) afterwards.forEach(this::report);
        else report(() -> { throw missing(expected.get(0), contracts.get(0), null); });
        return result[0];
    }

    private static void verifyException(Throwable t, List<ThrowsWhen> expected, List<Method> contracts) {
        if (t instanceof ContractViolation || expected.stream().anyMatch(w -> w.exception().isInstance(t))) return;
        if (!expected.isEmpty()) throw missing(expected.get(0), contracts.get(0), t);
        for (Method v : contracts)
            for (ThrowsWhen w : v.getAnnotationsByType(ThrowsWhen.class))
                if (w.exception().isInstance(t))
                    throw new ContractViolation(ContractViolation.Kind.ERROR_CASE, name(v),
                            t.getClass().getSimpleName() + " thrown although no error case applies").causedBy(t);
    }

    private static ContractViolation missing(ThrowsWhen w, Method m, Throwable instead) {
        return new ContractViolation(ContractViolation.Kind.ERROR_CASE, name(m), name(w.id(), w.text(), w.when())
                + ", expected " + w.exception().getSimpleName()).causedBy(instead);
    }

    /** The error cases that apply to these arguments. */
    public List<ThrowsWhen> errorCases(Object target, Method method, Object... args) {
        List<ThrowsWhen> l = new ArrayList<>();
        for (Method v : contracts(method, AopUtils.getTargetClass(target)))
            for (ThrowsWhen w : v.getAnnotationsByType(ThrowsWhen.class))
                if (Boolean.TRUE.equals(expression(w.when()).getValue(context(target, v, args), Boolean.class))) l.add(w);
        return l;
    }

    private static List<Object> values(String[] expressions, MethodBasedEvaluationContext ctx) {
        List<Object> l = new ArrayList<>();
        for (String o : expressions) l.add(Snapshot.strict(expression(o).getValue(ctx), o));
        return l;
    }

    private static void after(String b, String name, MethodBasedEvaluationContext ctx, List<Object> oldValues, Object result, Method m) {
        ctx.setVariable("result", result);
        ctx.setVariable("old", oldValues);
        verify(b, name, ctx, ContractViolation.Kind.POSTCONDITION, m);
    }

    private static String name(String id, String text, String expression) { return id + " \"" + text + "\" (" + expression + ")"; }
    private static String name(Method m) { return m.getDeclaringClass().getSimpleName() + "." + m.getName(); }

    /** In LOG mode, even a broken contract expression does not disturb the call. */
    private void report(Runnable interceptor) {
        if (mode == Mode.THROW) { interceptor.run(); return; }
        try { interceptor.run(); }
        catch (ContractViolation b) { LOG.warn("{}", b.getMessage()); }
        catch (RuntimeException e) { LOG.warn("Contract cannot be evaluated: {}", e.toString()); }
    }

    /** Whether the preconditions hold for these arguments, without calling the method. */
    public boolean valid(Object target, Method method, Object... args) {
        try {
            for (Method v : contracts(method, AopUtils.getTargetClass(target))) {
                Requires req = v.getAnnotation(Requires.class);
                if (req != null) for (String b : req.value()) verify(b, b, context(target, v, args), ContractViolation.Kind.PRECONDITION, v);
            }
            return true;
        } catch (ContractViolation b) {
            return false;
        }
    }

    /**
     * All methods that carry a contract for this call. If an interface has one, only interfaces count:
     * the implementation cannot rewrite its own contract.
     */
    static List<Method> contracts(Method method, Class<?> targetClass) {
        return CONTRACTS.computeIfAbsent(new Key(method, targetClass), k -> findContracts(method, targetClass));
    }

    private static List<Method> findContracts(Method method, Class<?> targetClass) {
        Method concrete = AopUtils.getMostSpecificMethod(method, targetClass);
        List<Method> found = new ArrayList<>();
        for (Class<?> i : ClassUtils.getAllInterfacesForClassAsSet(targetClass))
            for (Method m : i.getMethods())
                if (hasContract(m) && !found.contains(m)
                        && m.getName().equals(concrete.getName())
                        && AopUtils.getMostSpecificMethod(m, targetClass).equals(concrete)) found.add(m);
        if (found.isEmpty() && hasContract(concrete)) found.add(concrete);
        return found;
    }

    /** Whether this method or its type carries a contract. */
    public static boolean hasContract(Method m) {
        return m.getDeclaringClass().isAnnotationPresent(Invariant.class) || m.getAnnotationsByType(Rule.class).length > 0
                || m.getAnnotationsByType(ThrowsWhen.class).length > 0 || m.isAnnotationPresent(Modifies.class) || m.isAnnotationPresent(Requires.class) || m.isAnnotationPresent(Ensures.class);
    }

    private MethodBasedEvaluationContext context(Object target, Method contract, Object[] args) {
        if (args.length > 0 && NAMES.getParameterNames(contract) == null)
            throw new IllegalStateException("Parameter names of " + contract + " are missing; compile with the -parameters option");
        var ctx = new MethodBasedEvaluationContext(target, contract, args, NAMES);
        ContractFunctions.ALL.forEach(ctx::registerFunction);
        if (beans != null) ctx.setBeanResolver(new BeanFactoryResolver(beans));
        return ctx;
    }

    private static Expression expression(String text) {
        return EXPRESSIONS.computeIfAbsent(text, PARSER::parseExpression);
    }

    private static void verify(String b, String name, MethodBasedEvaluationContext ctx, ContractViolation.Kind kind, Method m) {
        if (!Boolean.TRUE.equals(expression(b).getValue(ctx, Boolean.class))) throw new ContractViolation(kind, name(m), name + bothSides(b, ctx));
    }

    /** For a comparison, both sides, so that the message is clear without a debugger. */
    private static String bothSides(String b, MethodBasedEvaluationContext ctx) {
        SpelNode k = ((SpelExpression) expression(b)).getAST();
        if (!(k instanceof Operator) || k.getChildCount() != 2 || k instanceof OpAnd || k instanceof OpOr) return "";
        try {
            return " [left: " + expression(k.getChild(0).toStringAST()).getValue(ctx)
                    + ", right: " + expression(k.getChild(1).toStringAST()).getValue(ctx) + "]";
        } catch (RuntimeException e) { return ""; }
    }
}

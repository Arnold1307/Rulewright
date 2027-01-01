package io.github.arnold1307.rulewright.test;

import io.github.arnold1307.rulewright.*;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.ProxyMethodInvocation;

/** Deliberately useless or wrong versions of a method. A useful contract rejects them. */
public enum Sabotage {
    DOES_NOTHING, RUNS_TWICE, WRONG_RESULT, SWALLOWS_ERROR;

    boolean passtZu(Method m) {
        return switch (this) {
            case DOES_NOTHING -> hasPostcondition(m);
            case RUNS_TWICE -> usesOldValues(m);
            case WRONG_RESULT -> hasPostcondition(m) && m.getReturnType() != void.class;
            case SWALLOWS_ERROR -> m.getAnnotationsByType(ThrowsWhen.class).length > 0;
        };
    }

    MethodInterceptor forMethod(Method m, ContractInterceptor interceptor) {
        return i -> {
            if (!i.getMethod().getName().equals(m.getName()) || i.getMethod().getParameterCount() != m.getParameterCount()) return i.proceed();
            boolean errorCase = !interceptor.errorCases(i.getThis(), m, i.getArguments()).isEmpty();
            if (errorCase != (this == SWALLOWS_ERROR)) return i.proceed();
            return switch (this) {
                case DOES_NOTHING, SWALLOWS_ERROR -> empty(i);
                case RUNS_TWICE -> { ((ProxyMethodInvocation) i).invocableClone().proceed(); yield i.proceed(); }
                case WRONG_RESULT -> wrong(i.proceed());
            };
        };
    }

    private static boolean hasPostcondition(Method m) {
        return m.isAnnotationPresent(Ensures.class) || m.getAnnotationsByType(Rule.class).length > 0;
    }

    private static boolean usesOldValues(Method m) {
        Ensures e = m.getAnnotation(Ensures.class);
        return e != null && e.old().length > 0 || Arrays.stream(m.getAnnotationsByType(Rule.class)).anyMatch(r -> r.old().length > 0);
    }

    private static Object empty(MethodInvocation i) {
        Class<?> t = i.getMethod().getReturnType();
        if (t == boolean.class) return false;
        if (t == char.class) return (char) 0;
        if (t == Optional.class) return Optional.empty();
        if (t == CompletableFuture.class || t == CompletionStage.class) return CompletableFuture.completedFuture(null);
        if (t == List.class || t == Collection.class) return new ArrayList<>();
        if (t == Set.class) return new HashSet<>();
        if (t == Map.class) return new HashMap<>();
        return t.isPrimitive() && t != void.class ? number(t, 0) : null;
    }

    private static Object wrong(Object w) {
        if (w instanceof CompletionStage<?> s) return s.thenApply(Sabotage::wrong);
        if (w instanceof Boolean b) return !b;
        if (w instanceof java.math.BigDecimal d) return d.add(java.math.BigDecimal.ONE);
        if (w instanceof Number n && number(n.getClass(), n.doubleValue() + 1) != null) return number(n.getClass(), n.doubleValue() + 1);
        if (w instanceof String s) return s + "x";
        if (w instanceof Optional<?>) return Optional.empty();
        if (w instanceof List<?>) return new ArrayList<>();
        if (w instanceof Set<?>) return new HashSet<>();
        if (w instanceof Map<?, ?>) return new HashMap<>();
        return null;
    }

    private static Object number(Class<?> t, double w) {
        if (t == int.class || t == Integer.class) return (int) w;
        if (t == long.class || t == Long.class) return (long) w;
        if (t == double.class || t == Double.class) return w;
        if (t == float.class || t == Float.class) return (float) w;
        if (t == short.class || t == Short.class) return (short) w;
        if (t == byte.class || t == Byte.class) return (byte) w;
        return null;
    }
}

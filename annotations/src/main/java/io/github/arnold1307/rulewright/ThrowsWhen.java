package io.github.arnold1307.rulewright;

import java.lang.annotation.*;

/**
 * A business error case: if {@code when} is true before the call, the method must throw {@code exception}.
 * If no such condition is true, it must not throw that exception.
 */
@Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
@Repeatable(ThrowsWhen.Numbers.class)
public @interface ThrowsWhen {
    String id();
    String text();
    String when();
    Class<? extends Throwable> exception();
    /** Acceptance criteria of the specification this proves, for example {@code "SPEC-20#AK-1"}. */
    String[] criteria() default {};

    @Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
    @interface Numbers { ThrowsWhen[] value(); }
}

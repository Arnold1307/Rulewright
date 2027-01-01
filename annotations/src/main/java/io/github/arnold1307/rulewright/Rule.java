package io.github.arnold1307.rulewright;

import java.lang.annotation.*;

/** A named business rule that holds after the call. Id and text appear in failure messages and the acceptance report. */
@Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
@Repeatable(Rule.Numbers.class)
public @interface Rule {
    /** Identifier, for example the requirement number. */
    String id();
    /** The rule in business language. */
    String text();
    /** SpEL as in {@link Ensures}: {@code #result}, {@code #old[i]}. */
    String holds();
    String[] old() default {};
    /** Acceptance criteria of the specification this proves, for example {@code "SPEC-20#AK-1"}. */
    String[] criteria() default {};

    @Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
    @interface Numbers { Rule[] value(); }
}

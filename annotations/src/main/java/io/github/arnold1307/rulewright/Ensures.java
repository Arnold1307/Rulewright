package io.github.arnold1307.rulewright;

import java.lang.annotation.*;

/** Postconditions in SpEL. {@code #result} is the return value, {@code #old[i]} the value of old()[i] before the call. */
@Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
public @interface Ensures {
    String[] value();
    String[] old() default {};
}

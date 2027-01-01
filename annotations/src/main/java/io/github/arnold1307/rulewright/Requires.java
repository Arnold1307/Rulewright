package io.github.arnold1307.rulewright;

import java.lang.annotation.*;

/** Preconditions in SpEL. {@code #name} is a parameter, method calls without a prefix go to the bean. */
@Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
public @interface Requires { String[] value(); }

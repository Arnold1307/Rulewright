package io.github.arnold1307.rulewright.test;

import java.lang.annotation.*;

/** Allowed test values for a parameter type, on the test class or test method. The method takes precedence. */
@Target({ElementType.TYPE, ElementType.METHOD}) @Retention(RetentionPolicy.RUNTIME) @Documented
@Repeatable(TestValues.Numbers.class)
public @interface TestValues {
    Class<?> type() default String.class;
    /** As text; converted to the type. */
    String[] value();

    @Target({ElementType.TYPE, ElementType.METHOD}) @Retention(RetentionPolicy.RUNTIME) @Documented
    @interface Numbers { TestValues[] value(); }
}

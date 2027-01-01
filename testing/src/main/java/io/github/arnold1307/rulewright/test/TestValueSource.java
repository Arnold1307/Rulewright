package io.github.arnold1307.rulewright.test;

import java.lang.annotation.*;

/**
 * On a method of the test class without parameters that returns a {@code List<X>}: its elements are the only test values
 * for parameters of type {@code X}. For request objects, null fields and dates relative to today, which
 * {@link TestValues} cannot express. Applies to all contract and comparison tests of the class.
 */
@Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
public @interface TestValueSource {}

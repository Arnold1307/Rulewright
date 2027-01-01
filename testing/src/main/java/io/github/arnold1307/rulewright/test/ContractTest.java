package io.github.arnold1307.rulewright.test;

import java.lang.annotation.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Checks a Spring bean against its contract using generated inputs. For methods of a Spring test such as
 * {@code @SpringBootTest}. With exactly one transaction manager, every attempt is rolled back.
 */
@Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
@Test @ExtendWith(ContractTestExtension.class)
public @interface ContractTest {
    /** The interface that carries the contract. */
    Class<?> value();
    /** Name of the bean if there are several. */
    String bean() default "";
    /** true for negative examples: the test only passes if the contract rejects this bean. */
    boolean expectViolation() default false;
    /** Also replaces the methods with useless versions; the contract must reject them. */
    boolean checkStrength() default true;
    /** Justified exceptions to that, such as {@code "set:RUNS_TWICE"} for idempotent calls. */
    String[] allowed() default {};
    int tries() default 1_000;
    int minValid() default 50;
    long seed() default 42;
    /** Maximum duration of one call; 0 disables it. */
    int timeoutSeconds() default 10;
}

package io.github.arnold1307.rulewright.test;

import java.lang.annotation.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** New version against the existing one: two beans must behave the same for the same inputs. */
@Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
@Test @ExtendWith(ContractTestExtension.class)
public @interface ComparisonTest {
    /** The shared interface; it does not need a contract. */
    Class<?> value();
    /** Name of the existing bean. */
    String baseline();
    /** Name of the new bean. */
    String candidate();
    int tries() default 1_000;
    long seed() default 42;
}

package io.github.arnold1307.rulewright.test;

import java.lang.annotation.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Fails as soon as a contract differs from its approved version. That version is a readable file in the project
 * and belongs in Git. Needs no Spring context.
 */
@Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
@Test @ExtendWith(ContractTestExtension.class)
public @interface ContractApproval {
    Class<?>[] value();
    String directory() default "src/test/contracts";
}

package io.github.arnold1307.rulewright;

import java.lang.annotation.*;

/**
 * The only database tables a successful call may change; {@code @Modifies({})} means none.
 * Checked in tests only, not at runtime.
 */
@Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME) @Documented
public @interface Modifies { String[] value(); }

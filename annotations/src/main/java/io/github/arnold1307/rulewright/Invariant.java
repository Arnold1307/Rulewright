package io.github.arnold1307.rulewright;

import java.lang.annotation.*;

/** Must hold after every call to a method of this interface. SpEL; method calls go to the bean. */
@Target(ElementType.TYPE) @Retention(RetentionPolicy.RUNTIME) @Documented
public @interface Invariant { String[] value(); }

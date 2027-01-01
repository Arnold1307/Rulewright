package io.github.arnold1307.rulewright;

/** What happens on a contract violation at runtime. */
public enum Mode {
    /** Throw an exception (default). */
    THROW,
    /** Only log a warning; the call continues unchanged. */
    LOG
}

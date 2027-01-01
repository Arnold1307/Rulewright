package io.github.arnold1307.rulewright;

/** A call has violated its contract. */
public class ContractViolation extends RuntimeException {
    public enum Kind { PRECONDITION, POSTCONDITION, INVARIANT, ERROR_CASE }
    private final Kind kind;
    private final String condition;

    public ContractViolation(Kind kind, String method, String condition) {
        super(kind + " violated in " + method + ": " + condition);
        this.kind = kind;
        this.condition = condition;
    }
    ContractViolation causedBy(Throwable t) { if (t != null) initCause(t); return this; }
    public Kind kind() { return kind; }
    public String condition() { return condition; }
}

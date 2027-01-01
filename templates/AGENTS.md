# Rules for AI agents (copy into the project's AGENTS.md or CLAUDE.md)

- Only change interfaces with `@Rule`, `@ThrowsWhen`, `@Requires`, `@Ensures`, `@Modifies` or `@Invariant`, the files in
  `src/test/contracts` and the acceptance tests (`@ContractTest`, `@ContractApproval`, `@ComparisonTest`, `@TestValues`)
  when the task explicitly asks for it.
- Never set `rulewright.approve`, use `checkStrength = false`, add to `allowed`, narrow test values or lower the number
  of tries to turn a test green.
- When a contract test fails, first follow the counterexample and fix the implementation.
- If a rule cannot be satisfied or contradicts another, stop and tell the human its id, the counterexample and the reason.
- Methods a contract uses to look at state (such as `balance(...)`) must return the real state.
- Only name an acceptance criterion in `criteria` if the rule really checks it. If a criterion cannot be expressed as a rule, say so.
- Before finishing, run `mvn test` and name the reports in `target/contracts`.

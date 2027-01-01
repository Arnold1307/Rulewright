# Rulewright

Checks existing and newly generated code in Spring Boot projects against contracts. A human writes the interface with the
rules, the AI writes the class behind it, and the build accepts it or rejects it with a counterexample. This is thorough
testing with generated inputs, not a mathematical proof. It is unrelated to Spring Cloud Contract, which checks the
interfaces between services.

Requires Java 17 or newer. Tested with Spring Boot 4.2.1 and 3.5.16.

## 1. Install the library

Run once in this folder; it then sits in your local Maven repository:

    mvn install

For a team or CI, add a `distributionManagement` section to the top-level `pom.xml` and run `mvn deploy` to your own Maven
repository. The library is not published on Maven Central.

## 2. Add it to an existing project

```xml
<!-- Annotations only, no further dependencies. Production behaves as before. -->
<dependency>
  <groupId>io.github.arnold1307</groupId>
  <artifactId>rulewright-annotations</artifactId>
  <version>0.6.0</version>
</dependency>
<!-- The checks, in tests -->
<dependency>
  <groupId>io.github.arnold1307</groupId>
  <artifactId>rulewright-test</artifactId>
  <version>0.6.0</version>
  <scope>test</scope>
</dependency>
```

Without `spring-boot-starter-parent`, also set `<maven.compiler.parameters>true</maven.compiler.parameters>`.

## 3. Write a contract

```java
@Invariant("total() == 150")
public interface AccountContract {
    long balance(String account);
    long total();

    @ThrowsWhen(id = "TRF-3", text = "No overdraft",
                when = "balance(#source) < #amount", exception = InsufficientFunds.class)
    @Rule(id = "TRF-5", text = "The full amount arrives",
          old = "balance(#destination)", holds = "balance(#destination) == #old[0] + #amount")
    @Modifies("account")
    void transfer(String source, String destination, long amount);
}
```

The existing class only gets `implements AccountContract`. Callers may keep injecting the concrete class. Annotations on
the class cannot weaken a contract on the interface.

| Annotation | Meaning |
| --- | --- |
| `@Rule` | Named business rule that holds after the call |
| `@ThrowsWhen` | Business error case: this exception must be thrown, and only then |
| `@Requires` | Precondition; tests discard inputs that violate it |
| `@Ensures` | Postcondition without an id |
| `@Invariant` | Holds after every call to the interface |
| `@Modifies` | The only database tables a successful call may change; tests only |

Expressions are SpEL: `#name` is a parameter, `#result` the return value, `#old[0]` the first value of `old` before the
call, `balance(...)` a call to the bean and `@jdbcTemplate...` a call to another bean. Asking another bean is worthwhile when
the AI also writes the queries, because a wrong query could otherwise hide a bug.

Built-in functions for collections: `#sum`, `#min`, `#max`, `#unique`, `#ascending`, `#sameElements`. Example:
`#sum(#result) == #amount`.

**Misleading contracts are rejected** at startup and in tests: misspelled parameters (SpEL silently turns them into
`null`), rules that do not depend on behaviour, comparisons with themselves, `=` instead of `==`, duplicate ids and unused
old values. Old lists and list arguments are copied; mutable objects are refused as old values.

## 4. Accept code

```java
@SpringBootTest
@TestValues({"A", "B", "C"})                  // allowed values for String
class AccountAcceptanceTest {
    @ContractApproval(AccountContract.class)
    void contractIsApproved() {}

    @ContractTest(AccountContract.class)
    void serviceKeepsContract() {}

    @ContractTest(value = AccountContract.class, bean = "withHiddenFee", expectViolation = true)
    void contractDetectsWrongVersion() {}     // negative example: checks the contract itself

    @ComparisonTest(value = AccountContract.class, baseline = "accountService", candidate = "newVersion")
    void newVersionBehavesTheSame() {}        // needs no contract, good for AI refactorings
}
```

- **Contract strength:** `@ContractTest` also replaces each method that has its own contract with useless versions (does nothing, runs twice,
  returns something wrong, swallows errors). If the contract accepts one, it is too weak and the test fails. Justified
  exception: `allowed = "set:RUNS_TWICE"`; disable with `checkStrength = false`.
- **Approval:** `@ContractApproval` compares the contract with the readable version in `src/test/contracts` and shows
  removed and added rules. A human approves with `mvn test -Drulewright.approve=true`; commit the file to Git.
- **Inputs:** numbers that appear in the contract and their neighbours are tested on purpose. Failing numbers, strings,
  lists and records are reduced to a simple counterexample.
- **Your own test values:** `@TestValues` lists simple values as text. A method with `@TestValueSource` that returns a
  `List<X>` supplies request objects, null fields or dates relative to today.
- **Time limit:** a call that takes longer than 10 seconds fails with its code location (`timeoutSeconds`).
- **Asynchronous:** methods returning `CompletableFuture` are checked once the result is there.
- With exactly one transaction manager, every attempt is rolled back. Do not put `@Transactional` on the test.
- Every `@ContractTest` writes an acceptance report to `target/contracts`.
- The test also fails when it proves nothing: too few valid inputs or an error case that never occurred.
- Without a Spring context: `ContractVerifier.of(AccountContract.class, MyService::new).verify()`.

### Link rules to acceptance criteria

If a rule comes from a specification, name the criterion:

```java
@Rule(id = "ROOM-3", text = "Exactly one booking is added", criteria = "SPEC-7#AK-3", old = "...", holds = "...")
```

`@ThrowsWhen` takes `criteria` too. Every `@ContractTest` then also writes `target/contracts/<Contract>.<test>.xml`: JUnit
XML with one result per linked rule, for any tool that reads test results.

- **Passed** only if the whole contract test passed, including contract strength.
- **Failed** for the rule that was violated. If the failure names no rule, such as an unexpected exception or a timeout, all
  linked rules of that method fail.
- **Skipped**, meaning not proven, for all other rules after a failure, because the check stops there.
- Negative examples write no evidence. Evidence of an earlier run is deleted first.

The approved version of the contract shows the criteria, so changing the link needs approval too. Rulewright does not read the
specification: it notices neither a criterion without a rule nor a criterion whose text has changed since.

## 5. Optional: check at runtime

Add `rulewright-starter` without test scope and begin with `rulewright.mode=log`: violations only appear in
the log. `rulewright.mode=throw` is the default, `rulewright.enabled=false` disables it. Violated postconditions
roll back a `@Transactional` method. Every check evaluates its expressions, including their database queries.

## 6. Guard against the AI changing the rules

- Copy `templates/AGENTS.md` and `templates/CODEOWNERS` into your project.
- The AI is technically able to approve a contract itself. Only the review in the pull request is reliable.
- Keep at least one negative example per contract.

## Limits

- The analysis finds known traps, not every wrong rule. A human has to read the contract.
- Calls within the same bean, private and final methods bypass the Spring proxy. The report hints at internal calls to
  contract methods, but does not check them.
- `Mono`, `Flux` and plain `Future` are rejected as unsupported.
- With `@Async`, work done on another thread is not rolled back. Rollback also does not cover e-mails, messages or
  `REQUIRES_NEW` transactions; replace such beans in tests.
- `@Modifies` reads all tables for every attempt, so use a small test database.
- `@ComparisonTest` compares return value, exception type and queries without parameters, not the whole database.
- Never run it against a production database.

## Contents

- `annotations`, `starter`, `testing`: the three parts of the library
- `example`: new project with Spring Boot 4 and JDBC
- `existing-project`: Spring Boot 3.5 with JPA and a contract added later

Both projects use the library through Maven only: after `mvn install`, run `mvn test` there.

## Changes

**0.6.0:** Rules name the acceptance criteria they prove (`criteria`), and each contract test writes one JUnit result per linked
rule. Contracts without `criteria` behave as before; their approved versions stay valid.

**0.5.0:** `@TestValueSource` supplies test values from a method: request objects, null fields, dates relative to today.

**0.4.0:** The library is now called Rulewright (before: spring-contract-guard). To upgrade, replace the artifact names
(`rulewright-annotations`, `rulewright-test`, `rulewright-starter`), the package (`io.github.arnold1307.rulewright`) and
the property prefix (`rulewright.`). The annotations keep their names.

**0.3.0:** Everything is in English now. Artifacts, packages, annotations and properties have new names, so projects using 0.1.0 or
0.2.0 have to replace dependencies and imports. New: asynchronous methods, time limit, `@Modifies`, collection
functions, boundary values and simpler counterexamples.

## License & Security

Licensed under the [MIT License](LICENSE). Please report security vulnerabilities privately as described in [SECURITY.md](SECURITY.md).

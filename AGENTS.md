# Rules for AI Agents

- Do not weaken `ContractAnalysis`, `Sabotage`, approval checks, or assertions in `ContractVerifierTest` just to make a build or test pass.
- Treat `annotations`, `starter`, and `testing` as a cohesive library contract: keep version numbers aligned across root `pom.xml`, submodules, `example`, `existing-project`, and `README.md`.
- Keep changes minimal and preserve Java 17 compatibility (`<maven.compiler.release>17</maven.compiler.release>`).
- Never modify approval files or skip negative examples to silence failures.
- Before finishing, run `mvn clean install`, `mvn -f example/pom.xml clean test`, `mvn -f existing-project/pom.xml clean test`, and `git diff --check`.

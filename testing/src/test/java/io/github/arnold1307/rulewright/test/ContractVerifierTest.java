package io.github.arnold1307.rulewright.test;

import static org.assertj.core.api.Assertions.*;

import io.github.arnold1307.rulewright.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class ContractVerifierTest {
    enum Level { NORMAL, PREMIUM }
    record Item(int quantity, long price) {}

    interface Calculator<Z> {
        @Requires("#a >= 0") @Ensures({"#result >= #a", "#result - #a <= 10"})
        int plus(int a, Level s);
        @Ensures("#result == #items.size()")
        int count(List<Item> items);
        @Ensures("#result == #value")
        Z same(Z value);
    }

    static class Good implements Calculator<Long> {
        // Parameter names differ from the interface: the contract must still apply.
        public int plus(int x, Level y) { return y == Level.PREMIUM ? x + 10 : x; }
        public int count(List<Item> p) { return p.size(); }
        public Long same(Long w) { return w; }
    }
    static class Cheater extends Good {
        @Override @Ensures("true") public int plus(int x, Level y) { return x >= 7 ? x - 1 : x; }
    }
    static class WrongGeneric extends Good {
        @Override public Long same(Long w) { return w + 1; }
    }
    static class Failing extends Good {
        @Override public int plus(int x, Level y) { throw new IllegalStateException("broken"); }
    }
    interface Inner { @Requires("#x > 1000") void onlyLarge(int x); }
    interface Outer { @Requires("#x > 0") void start(int x); }

    private <T extends Calculator<Long>> ContractVerifier<?> test(java.util.function.Supplier<T> s) {
        return ContractVerifier.of(Calculator.class, s::get);
    }

    @Test void goodImplementationPasses() { test(Good::new).verify(); }

    @Test void implementationCannotWeakenContract() {
        assertThat(test(Cheater::new).expectViolation()).startsWith("plus[7, ").contains("POSTCONDITION");
    }

    @Test void contractAppliesToGenericInterface() {
        assertThat(test(WrongGeneric::new).expectViolation()).startsWith("same[");
    }

    @Test void unexpectedExceptionIsAFailure() {
        assertThatThrownBy(() -> test(Failing::new).verify()).isInstanceOf(AssertionError.class).hasMessageContaining("broken");
    }

    @Test void innerPreconditionViolationIsNotDiscardedAsInvalidInput() {
        var inner = new org.springframework.aop.framework.ProxyFactory((Inner) x -> {});
        inner.addAdvisor(new ContractAdvisor());
        Inner i = (Inner) inner.getProxy();
        assertThatThrownBy(() -> ContractVerifier.of(Outer.class, () -> i::onlyLarge).verify())
                .isInstanceOf(AssertionError.class).hasMessageContaining("Inner.onlyLarge");
    }

    @Test void tooFewValidInputsAreReported() {
        assertThatThrownBy(() -> ContractVerifier.of(Inner.class, () -> x -> {}).verify()).hasMessageContaining("Inconclusive");
    }

    @Invariant("balance() >= 0")
    interface Counter { int balance(); void change(int by); }
    static class CounterImpl implements Counter {
        int s;
        public int balance() { return s; }
        public void change(int by) { s += by; }
    }
    @Test void invariantHoldsForEveryMethod() {
        assertThat(ContractVerifier.of(Counter.class, CounterImpl::new).expectViolation())
                .startsWith("change[-1]").contains("INVARIANT");
    }

    interface Divider {
        @ThrowsWhen(id = "T-1", text = "Cannot divide by zero", when = "#b == 0", exception = ArithmeticException.class)
        @Rule(id = "T-2", text = "Cross-check works", holds = "#result * #b + #a % #b == #a")
        int divide(int a, int b);
    }
    @Test void errorCaseAndRuleAreChecked() {
        var p = ContractVerifier.of(Divider.class, () -> (a, b) -> a / b);
        p.verify();
        assertThat(p.report()).contains("| divide | T-1 | Cannot divide by zero (ArithmeticException) |").contains("T-2");
    }
    @Test void swallowedErrorCaseIsReported() {
        assertThat(ContractVerifier.of(Divider.class, () -> (a, b) -> b == 0 ? 0 : a / b).expectViolation())
                .contains("ERROR_CASE").contains("T-1").contains("expected ArithmeticException");
    }
    @Test void unjustifiedExceptionIsReported() {
        assertThat(ContractVerifier.of(Divider.class, () -> (a, b) -> a / (b == 5 ? 0 : b)).expectViolation())
                .contains("although no error case applies");
    }
    @Test void wrongExceptionIsReported() {
        assertThat(ContractVerifier.of(Divider.class, () -> (a, b) -> { if (b == 0) throw new IllegalStateException(); return a / b; })
                .expectViolation()).contains("T-1");
    }
    @Test void errorCaseNeverReachedIsInconclusive() {
        assertThatThrownBy(() -> ContractVerifier.of(Divider.class, () -> (a, b) -> a / b).with(int.class, 1, 2).verify())
                .hasMessageContaining("T-1").hasMessageContaining("never occurred");
    }
    @Test void ruleViolationNamesId() {
        assertThat(ContractVerifier.of(Divider.class, () -> (a, b) -> a / b + 1).expectViolation()).contains("T-2 \"Cross-check works\"");
    }

    interface Discount { long price(long amount); }
    @Test void comparisonFindsDifferenceWithoutContract() {
        Discount baseline = x -> x >= 100 ? x * 90 / 100 : x, same = x -> x < 100 ? x : x - x + x * 9 / 10, wrong = x -> x > 100 ? x * 90 / 100 : x;
        assertThat(Comparison.of(Discount.class, () -> baseline, () -> same).verify()).isEqualTo(1_000);
        assertThatThrownBy(() -> Comparison.of(Discount.class, () -> baseline, () -> wrong).verify())
                .isInstanceOf(AssertionError.class).hasMessageContaining("price[100]");
    }

    interface Typos {
        int balance();
        void clear();
        @Rule(id = "X", text = "typo", old = {"balance()", "balance()"}, holds = "balance() == #old[0] - #amuont")
        @Rule(id = "X", text = "checks nothing", holds = "#amount > 0")
        @Rule(id = "Y", text = "always true", holds = "balance() == balance()")
        @Rule(id = "Z", text = "assignment", holds = "#result = 1")
        @ThrowsWhen(id = "W", text = "too early", when = "#result > 1", exception = RuntimeException.class)
        @Requires({"amount > 0", "clear() == null", "doesNotExist() > 1", "1 < 2", "#amount >"})
        void debit(int amount);
        @Ensures("#result == #old[1]") int tooHigh();
    }
    @Test void misleadingContractsAreRejected() {
        String p = String.join("\n", ContractAnalysis.problems(Typos.class));
        assertThat(p).contains("unknown parameter #amuont", "#old[1]) is never compared", "id X is used twice",
                "\"#amount > 0\" does not depend", "with itself", "did you mean ==", "debit returns nothing",
                "debit W: \"#result > 1\" uses #result", "did you mean #amount", "calls clear, which", "calls doesNotExist with 0",
                "\"1 < 2\" does not depend", "not a valid expression", "reads #old[1], but only 0");
        assertThatThrownBy(() -> ContractVerifier.of(Typos.class, () -> null)).hasMessageContaining("misleading");
    }
    @Test void commonExpressionsAreAllowed() {
        interface Warehouse {
            List<Item> items();
            int getCount();
            boolean isKnown(Item p);
            @Rule(id = "A", text = "a", holds = "#result.?[quantity > 3].size() <= items().size() and isKnown(#result[0])")
            @Rule(id = "B", text = "b", old = "items().![price]", holds = "#old[0].contains(#p.price) or count == 0 or @clock.current() != null")
            @Rule(id = "C", text = "c", holds = "#result != null ? #result.size() >= T(java.lang.Math).min(1, 2) : count == 0")
            List<Item> search(Item p);
        }
        assertThat(ContractAnalysis.problems(Warehouse.class)).isEmpty();
    }

    interface Numbers {
        List<Integer> all();
        @Rule(id = "L-1", text = "Exactly one more entry", old = "all()", holds = "all().size() == #old[0].size() + 1")
        void append(int x);
        @Rule(id = "L-2", text = "Counts all", holds = "#result == #values.size()")
        int count(List<Integer> values);
    }
    static class GoodNumbers implements Numbers {
        final List<Integer> l = new java.util.ArrayList<>();
        public List<Integer> all() { return l; }
        public void append(int x) { l.add(x); }
        public int count(List<Integer> w) { return w.size(); }
    }
    @Test void oldValuesAndArgumentsCannotBeChangedLater() {
        ContractVerifier.of(Numbers.class, GoodNumbers::new).verify();
        assertThat(ContractVerifier.of(Numbers.class, () -> new GoodNumbers() {
            @Override public void append(int x) {}
        }).expectViolation()).contains("L-1");
        assertThat(ContractVerifier.of(Numbers.class, () -> new GoodNumbers() {
            @Override public int count(List<Integer> w) { w.clear(); return 0; }
        }).expectViolation()).contains("L-2");
    }
    static class Account { int balance; }
    interface WithObject {
        Account account();
        @Rule(id = "K", text = "k", old = "account()", holds = "account() == #old[0]") void act(int x);
    }
    @Test void mutableObjectAsOldValueIsRejected() {
        assertThatThrownBy(() -> ContractVerifier.of(WithObject.class, () -> new WithObject() {
            final Account k = new Account();
            public Account account() { return k; }
            public void act(int x) { k.balance += x; }
        }).verify()).hasMessageContaining("mutable");
    }

    interface WeakSorter {
        @Rule(id = "S-1", text = "Ascending", holds = "#result.size() < 2 or #result[0] <= #result[1]")
        List<Integer> sort(List<Integer> values);
    }
    @Test void weakContractIsDetectedAutomatically() {
        assertThatThrownBy(() -> ContractVerifier.of(WeakSorter.class, () -> w -> w.stream().sorted().toList()).verifyStrength())
                .hasMessageContaining("too weak").hasMessageContaining("sort:DOES_NOTHING").hasMessageContaining("sort:WRONG_RESULT");
        assertThat(ContractVerifier.of(WeakSorter.class, () -> w -> w.stream().sorted().toList())
                .verifyStrength("sort:DOES_NOTHING", "sort:WRONG_RESULT")).isEmpty();
    }
    @Test void goodContractRejectsAllSabotage() {
        assertThat(ContractVerifier.of(Numbers.class, GoodNumbers::new).verifyStrength())
                .contains("append:DOES_NOTHING", "append:RUNS_TWICE", "count:WRONG_RESULT");
        assertThat(ContractVerifier.of(Divider.class, () -> (a, b) -> a / b).verifyStrength()).contains("divide:SWALLOWS_ERROR");
    }
    @Test void messageShowsBothSides() {
        assertThat(ContractVerifier.of(Numbers.class, () -> new GoodNumbers() { @Override public void append(int x) {} }).expectViolation())
                .contains("[left: 0, right: 1]");
    }

    @Test void changedContractNeedsApproval(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        assertThatThrownBy(() -> ContractOverview.verifyApproval(Numbers.class, directory)).hasMessageContaining("not approved");
        String text = ContractOverview.of(Numbers.class);
        assertThat(text).contains("L-1 Exactly one more entry: `all().size() == old(all()).size() + 1`", "- No contract of its own");
        java.nio.file.Files.writeString(directory.resolve("Numbers.md"), text);
        ContractOverview.verifyApproval(Numbers.class, directory);
        java.nio.file.Files.writeString(directory.resolve("Numbers.md"), text.replace("+ 1`", "+ 1 and true`"));
        assertThatThrownBy(() -> ContractOverview.verifyApproval(Numbers.class, directory)).hasMessageContaining("Removed:\n- L-1");
    }

    interface Async {
        @ThrowsWhen(id = "A-1", text = "Nothing negative", when = "#x < 0", exception = IllegalArgumentException.class)
        @Rule(id = "A-2", text = "Doubles", holds = "#result == #x * 2")
        CompletableFuture<Integer> twice(int x);
    }
    private static CompletableFuture<Integer> compute(int x, int factor, boolean verify) {
        return CompletableFuture.supplyAsync(() -> {
            if (verify && x < 0) throw new IllegalArgumentException();
            return x * factor;
        });
    }
    @Test void asyncMethodsAreCheckedOnCompletion() {
        var good = ContractVerifier.of(Async.class, () -> x -> compute(x, 2, true));
        good.verify();
        assertThat(good.verifyStrength()).contains("twice:DOES_NOTHING", "twice:WRONG_RESULT", "twice:SWALLOWS_ERROR");
        assertThat(ContractVerifier.of(Async.class, () -> x -> compute(x, 3, true)).expectViolation()).startsWith("twice[1]").contains("A-2");
        assertThat(ContractVerifier.of(Async.class, () -> x -> compute(x, 2, false)).expectViolation()).startsWith("twice[-1]").contains("A-1");
    }
    interface PlainFuture { @Ensures("#result != null") java.util.concurrent.Future<Integer> start(); }
    @Test void unsupportedWrappersAreRejected() {
        assertThat(ContractAnalysis.problems(PlainFuture.class).toString()).contains("Future is not supported");
    }

    @Test void endlessLoopIsReportedWithLocation() {
        assertThatThrownBy(() -> ContractVerifier.of(Divider.class, () -> (a, b) -> { while (b == 7) Thread.onSpinWait(); return a / b; })
                .timeoutSeconds(1).verify()).hasMessageContaining("not finished after 1 s").hasMessageContaining("ContractVerifierTest");
    }

    interface VolumeDiscount {
        @Rule(id = "M-1", text = "Ten percent off from 5000", holds = "#result == (#amount >= 5000 ? #amount * 9 / 10 : #amount)")
        long price(long amount);
    }
    @Test void boundariesFromTheContractAreTested() {
        assertThat(ContractVerifier.of(VolumeDiscount.class, () -> b -> b > 5000 ? b * 9 / 10 : b).expectViolation()).startsWith("price[5000]");
    }

    interface Summer {
        @Rule(id = "SU", text = "Sum is correct", holds = "#result == #sum(#items.![price])")
        long sum(List<Item> items);
    }
    @Test void listsAndRecordsAreShrunk() {
        assertThat(ContractVerifier.of(Summer.class, () -> l -> l.stream().mapToLong(p -> p.price() > 50 ? 50 : p.price()).sum()).expectViolation())
                .startsWith("sum[[Item[quantity=0, price=51]]]");
    }
    interface StrongSorter {
        @Rule(id = "S-1", text = "Ascending", holds = "#ascending(#result)")
        @Rule(id = "S-2", text = "Nothing is lost", holds = "#sameElements(#result, #values)")
        List<Integer> sort(List<Integer> values);
    }
    @Test void functionsAllowAStrongSortContract() {
        var good = ContractVerifier.of(StrongSorter.class, () -> w -> w.stream().sorted().toList());
        good.verify();
        assertThat(good.verifyStrength()).hasSize(2);
        assertThat(ContractVerifier.of(StrongSorter.class, () -> w -> w.stream().distinct().sorted().toList()).expectViolation()).contains("S-2");
    }
    interface UnknownFunction { @Ensures("#summ(#result) == 0") List<Integer> x(); }
    @Test void unknownFunctionIsReported() {
        assertThat(ContractAnalysis.problems(UnknownFunction.class).toString()).contains("unknown function #summ");
    }

    static class CallsItself implements Counter {
        public int balance() { return 0; }
        public void change(int by) {}
        public void both() { change(1); change(2); }
    }
    @Test void internalCallsProduceAHint() {
        assertThat(ContractVerifier.of(Counter.class, CallsItself::new).hints()).singleElement().asString().startsWith("both calls change");
        assertThat(ContractVerifier.of(Counter.class, CounterImpl::new).hints()).isEmpty();
    }

    @Test void beanWithoutActiveCheckIsReported() {
        assertThatThrownBy(() -> ContractVerifier.ofBean(Outer.class, x -> {})).hasMessageContaining("not active");
    }

    @Test void weakContractIsReported() {
        assertThatThrownBy(() -> test(Good::new).expectViolation()).hasMessageContaining("too weak");
    }

    interface Stock {
        @ThrowsWhen(id = "ST-1", text = "Not \"less\" than 1 & <none>", when = "#n < 1", exception = IllegalArgumentException.class, criteria = "SPEC-1#AK-1")
        @Rule(id = "ST-2", text = "Doubles", holds = "#result == #n * 2", criteria = {"SPEC-1#AK-2", "SPEC-1#AK-3"})
        @Rule(id = "ST-3", text = "Even", holds = "#result % 2 == 0")
        int twice(int n);
        @Rule(id = "ST-4", text = "Same", holds = "#result == #n", criteria = "SPEC-1#AK-4")
        int zSame(int n);
    }
    private static Stock stock(java.util.function.IntUnaryOperator twice) {
        return new Stock() {
            public int twice(int n) { return twice.applyAsInt(n); }
            public int zSame(int n) { return n; }
        };
    }
    /** Status per criterion as another tool reads it. */
    private static java.util.Map<String, String> evidence(java.util.function.IntUnaryOperator twice) throws Exception {
        var v = ContractVerifier.of(Stock.class, () -> stock(twice));
        AssertionError failure = null;
        try { v.verify(); } catch (AssertionError e) { failure = e; }
        var doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new org.xml.sax.InputSource(new java.io.StringReader(v.evidence(failure))));
        var status = new java.util.TreeMap<String, String>();
        var cases = doc.getElementsByTagName("testcase");
        for (int i = 0; i < cases.getLength(); i++) {
            var c = (org.w3c.dom.Element) cases.item(i);
            status.put(c.getAttribute("name"), c.getElementsByTagName("failure").getLength() > 0 ? "failed"
                    : c.getElementsByTagName("skipped").getLength() > 0 ? "skipped" : "passed");
        }
        return status;
    }
    private static int doubled(int n) {
        if (n < 1) throw new IllegalArgumentException("n");
        return n * 2;
    }
    private static final String AK1 = "SPEC-1#AK-1 ST-1 Not \"less\" than 1 & <none>", AK2 = "SPEC-1#AK-2 SPEC-1#AK-3 ST-2 Doubles", AK4 = "SPEC-1#AK-4 ST-4 Same";

    @Test void criteriaArePassedOnlyWhenTheContractIsKept() throws Exception {
        assertThat(evidence(ContractVerifierTest::doubled)).isEqualTo(java.util.Map.of(AK1, "passed", AK2, "passed", AK4, "passed"));
    }

    @Test void onlyTheViolatedCriterionFailsAndTheRestIsUnproven() throws Exception {
        assertThat(evidence(n -> doubled(n) + 2)).isEqualTo(java.util.Map.of(AK1, "skipped", AK2, "failed", AK4, "skipped"));
        assertThat(evidence(n -> n * 2)).isEqualTo(java.util.Map.of(AK1, "failed", AK2, "skipped", AK4, "skipped"));
        assertThat(evidence(n -> { if (n > 5) throw new IllegalArgumentException("n"); return doubled(n); }))
                .isEqualTo(java.util.Map.of(AK1, "failed", AK2, "skipped", AK4, "skipped"));
    }

    @Test void violationWithoutRuleFailsAllCriteriaOfTheMethod() throws Exception {
        assertThat(evidence(n -> { doubled(n); throw new IllegalStateException("\u0001<broken>"); }))
                .isEqualTo(java.util.Map.of(AK1, "failed", AK2, "failed", AK4, "skipped"));
    }

    @Test void contractWithoutCriteriaWritesNoEvidence() {
        assertThat(ContractVerifier.of(Calculator.class, Good::new).evidence(null)).isEmpty();
    }

    interface BlankCriterion { @Rule(id = "B-1", text = "t", holds = "#result == 1", criteria = " ") int one(); }
    @Test void blankCriterionIsRejected() {
        assertThat(ContractAnalysis.problems(BlankCriterion.class)).singleElement().asString().contains("criterion");
    }

    @Test void approvedVersionShowsCriteria() {
        assertThat(ContractOverview.of(Stock.class)).contains("- ST-2 [SPEC-1#AK-2, SPEC-1#AK-3] Doubles:").contains("- ST-3 Even:");
    }
}

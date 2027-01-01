package io.github.arnold1307.rulewright.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.AnnotatedElement;
import java.nio.file.*;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.ApplicationContext;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

class ContractTestExtension implements BeforeTestExecutionCallback {
    private static final boolean HAS_JDBC = ClassUtils.isPresent(
            "org.springframework.jdbc.core.JdbcTemplate", ContractTestExtension.class.getClassLoader());
    private static final boolean HAS_TX = ClassUtils.isPresent(
            "org.springframework.transaction.PlatformTransactionManager", ContractTestExtension.class.getClassLoader());

    @Override
    public void beforeTestExecution(ExtensionContext test) {
        ContractTest a = test.getRequiredTestMethod().getAnnotation(ContractTest.class);
        if (a != null) start(a, a.value(), test);
        ContractApproval f = test.getRequiredTestMethod().getAnnotation(ContractApproval.class);
        if (f != null) for (Class<?> c : f.value()) ContractOverview.verifyApproval(c, Path.of(f.directory()));
        ComparisonTest v = test.getRequiredTestMethod().getAnnotation(ComparisonTest.class);
        if (v != null) compare(v, v.value(), test);
    }

    private <T> void compare(ComparisonTest v, Class<T> type, ExtensionContext test) {
        ApplicationContext spring = SpringExtension.getApplicationContext(test);
        T baseline = spring.getBean(v.baseline(), type), candidate = spring.getBean(v.candidate(), type);
        var comparison = Comparison.of(type, () -> baseline, () -> candidate).tries(v.tries()).seed(v.seed());
        sources(comparison::withValues, test);
        values(comparison::withValues, test.getRequiredTestClass());
        values(comparison::withValues, test.getRequiredTestMethod());
        if (HAS_TX) Rollback.set(comparison::withRollback, spring);
        comparison.verify();
    }

    private <T> void start(ContractTest a, Class<T> contract, ExtensionContext test) {
        ApplicationContext spring = SpringExtension.getApplicationContext(test);
        T bean = a.bean().isEmpty() ? spring.getBean(contract) : spring.getBean(a.bean(), contract);
        var verifier = ContractVerifier.ofBean(contract, bean)
                .tries(a.tries()).minValid(a.minValid()).seed(a.seed())
                .timeoutSeconds(a.timeoutSeconds());
        sources(verifier::withValues, test);
        values(verifier::withValues, test.getRequiredTestClass());
        values(verifier::withValues, test.getRequiredTestMethod());
        if (HAS_TX) Rollback.set(verifier::withRollback, spring);
        if (HAS_JDBC) spring.getBeanProvider(DataSource.class).ifUnique(verifier::withDatabase);
        String title = "# Acceptance report " + contract.getSimpleName() + "\n\nChecked class: " + AopUtils.getTargetClass(bean).getName()
                + "\n\nResult: ";
        writeEvidence(test, contract, "");
        try {
            if (a.expectViolation()) {
                write(test, contract, title + "**rejected as expected** (negative example)\n\n" + verifier.expectViolation() + "\n");
            } else {
                verifier.verify();
                String strength = "Contract strength: not checked\n";
                if (a.checkStrength()) {
                    strength = "Contract strength: the contract rejects these wrong versions\n\n";
                    for (String s : verifier.verifyStrength(a.allowed())) strength += "- " + s + "\n";
                }
                for (String s : a.allowed()) strength += "- Allowed as an exception: " + s + "\n";
                for (String h : verifier.hints()) strength += "\nHint: " + h + "\n";
                write(test, contract, title + "**contract kept** for all checked inputs (not a proof)\n\n"
                        + verifier.report() + "\n" + strength + "\n" + ContractOverview.of(contract).replaceFirst("# ", "## ").replace("\n## ", "\n### "));
                writeEvidence(test, contract, verifier.evidence(null));
            }
        } catch (AssertionError e) {
            write(test, contract, title + "**NOT passed**\n\n" + e.getMessage() + "\n");
            if (!a.expectViolation()) writeEvidence(test, contract, verifier.evidence(e));
            throw e;
        }
    }

    private static void write(ExtensionContext test, Class<?> contract, String text) {
        try {
            Files.writeString(report(test, contract, ".md"), text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Without content, removes the evidence of an earlier run so that it cannot prove anything today. */
    private static void writeEvidence(ExtensionContext test, Class<?> contract, String xml) {
        try {
            Path file = report(test, contract, ".xml");
            if (xml.isEmpty()) Files.deleteIfExists(file);
            else Files.writeString(file, xml);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path report(ExtensionContext test, Class<?> contract, String suffix) throws IOException {
        Path directory = Path.of(Files.isDirectory(Path.of("build")) ? "build" : "target", "contracts");
        Files.createDirectories(directory);
        return directory.resolve(contract.getSimpleName() + "." + test.getRequiredTestMethod().getName() + suffix);
    }

    private static void sources(BiConsumer<Class<?>, Object[]> target, ExtensionContext test) {
        for (var m : ReflectionUtils.getUniqueDeclaredMethods(test.getRequiredTestClass())) {
            if (!m.isAnnotationPresent(TestValueSource.class)) continue;
            Class<?> type = org.springframework.core.ResolvableType.forMethodReturnType(m).as(java.util.List.class).getGeneric(0).resolve();
            if (type == null || m.getParameterCount() > 0)
                throw new AssertionError("@TestValueSource method " + m.getName() + " must have no parameters and return a List<X>");
            ReflectionUtils.makeAccessible(m);
            var values = (java.util.List<?>) ReflectionUtils.invokeMethod(m, test.getRequiredTestInstance());
            if (values == null || values.isEmpty()) throw new AssertionError("@TestValueSource method " + m.getName() + " returned no values");
            target.accept(type, values.toArray());
        }
    }

    private static void values(BiConsumer<Class<?>, Object[]> target, AnnotatedElement location) {
        for (TestValues w : location.getAnnotationsByType(TestValues.class)) {
            Object[] values = Arrays.stream(w.value())
                    .map(t -> convert(t, ClassUtils.resolvePrimitiveIfNecessary(w.type()))).toArray();
            target.accept(w.type(), values);
        }
    }

    private static Object convert(String text, Class<?> type) {
        if (type.getName().startsWith("java.time."))
            return ReflectionUtils.invokeMethod(Objects.requireNonNull(ReflectionUtils.findMethod(type, "parse", CharSequence.class)), null, text);
        return DefaultConversionService.getSharedInstance().convert(text, type);
    }

    /** Separate class so that spring-tx stays optional. */
    private static class Rollback {
        static void set(Consumer<PlatformTransactionManager> target, ApplicationContext spring) {
            if (TransactionSynchronizationManager.isActualTransactionActive())
                throw new AssertionError("The test runs inside a transaction (@Transactional), so attempts could not be rolled back one by one; "
                        + "remove @Transactional from the test and save the test data beforehand");
            spring.getBeanProvider(PlatformTransactionManager.class).ifUnique(target);
        }
    }
}

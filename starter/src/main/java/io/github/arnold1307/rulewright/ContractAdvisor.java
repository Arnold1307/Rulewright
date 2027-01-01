package io.github.arnold1307.rulewright;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.StaticMethodMatcherPointcutAdvisor;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;

/** Attaches the check to every bean method with a contract. Runs as the innermost advisor. */
public class ContractAdvisor extends StaticMethodMatcherPointcutAdvisor implements BeanFactoryAware {
    private final transient ContractInterceptor interceptor;
    private final Set<Class<?>> analyzed = ConcurrentHashMap.newKeySet();

    public ContractAdvisor() { this(Mode.THROW); }
    public ContractAdvisor(Mode mode) { this(new ContractInterceptor(mode)); }
    private ContractAdvisor(ContractInterceptor p) { super(p); this.interceptor = p; }

    public Mode mode() { return interceptor.mode(); }
    public ContractInterceptor interceptor() { return interceptor; }

    @Override public void setBeanFactory(BeanFactory f) { interceptor.setBeanFactory(f); }

    @Override
    public boolean matches(Method method, Class<?> targetClass) {
        var contracts = ContractInterceptor.contracts(method, targetClass);
        for (Method v : contracts) if (analyzed.add(v.getDeclaringClass())) analyze(v.getDeclaringClass());
        return !contracts.isEmpty();
    }

    private void analyze(Class<?> contract) {
        List<String> problems = ContractAnalysis.problems(contract);
        if (problems.isEmpty()) return;
        String text = "Contract " + contract.getSimpleName() + " is misleading:\n- " + String.join("\n- ", problems);
        if (mode() == Mode.LOG) { LoggerFactory.getLogger(ContractAdvisor.class).warn(text); return; }
        analyzed.remove(contract);
        throw new IllegalStateException(text);
    }
}

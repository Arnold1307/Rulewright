package io.github.arnold1307.rulewright;

import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.*;
import org.springframework.core.Ordered;
import org.springframework.core.PriorityOrdered;
import org.springframework.core.env.Environment;
import org.springframework.transaction.interceptor.BeanFactoryTransactionAttributeSourceAdvisor;

/** Disable with {@code rulewright.enabled=false}, only log with {@code rulewright.mode=log}. */
@AutoConfiguration
@ConditionalOnProperty(name = "rulewright.enabled", havingValue = "true", matchIfMissing = true)
@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
public class ContractAutoConfiguration {
    @Bean @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static ContractAdvisor contractAdvisor(Environment env) {
        return new ContractAdvisor(Binder.get(env).bind("rulewright.mode", Mode.class).orElse(Mode.THROW));
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(BeanFactoryTransactionAttributeSourceAdvisor.class)
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static class Transactions {
        @Bean @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
        static TransactionOutside contractTransactionOutside() { return new TransactionOutside(); }
    }

    /** Puts @Transactional outside the check so that a violated postcondition rolls back. */
    static class TransactionOutside implements BeanPostProcessor, PriorityOrdered {
        @Override public Object postProcessBeforeInitialization(Object bean, String name) {
            if (bean instanceof BeanFactoryTransactionAttributeSourceAdvisor a && a.getOrder() == Ordered.LOWEST_PRECEDENCE)
                a.setOrder(Ordered.LOWEST_PRECEDENCE - 1);
            return bean;
        }
        @Override public int getOrder() { return Ordered.HIGHEST_PRECEDENCE; }
    }
}

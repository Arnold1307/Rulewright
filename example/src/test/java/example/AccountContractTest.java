package example;

import static org.assertj.core.api.Assertions.*;

import io.github.arnold1307.rulewright.ContractViolation;
import io.github.arnold1307.rulewright.test.ContractApproval;
import io.github.arnold1307.rulewright.test.ContractTest;
import io.github.arnold1307.rulewright.test.TestValueSource;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
class AccountContractTest {
    /** Negative example: from 40 upwards, 1 disappears as a fee. */
    static class WithHiddenFee extends AccountService {
        WithHiddenFee(JdbcTemplate db) { super(db); }
        @Override @Transactional public void transfer(String source, String destination, long amount) {
            validate(source, destination, amount);
            post(source, -amount);
            post(destination, amount >= 40 ? amount - 1 : amount);
        }
    }
    @TestConfiguration static class Broken {
        @Bean(defaultCandidate = false) AccountContract withHiddenFee(JdbcTemplate db) { return new WithHiddenFee(db); }
    }

    @TestValueSource List<String> accounts() { return List.of("A", "B", "C"); }

    @Autowired AccountContract service;
    @Autowired @Qualifier("withHiddenFee") AccountContract withHiddenFee;

    @ContractApproval(AccountContract.class)
    void contractIsApproved() {}

    @ContractTest(value = AccountContract.class, bean = "accountService")
    void serviceKeepsContract() {
        assertThat(service.balance("A")).as("all attempts rolled back").isEqualTo(100);
    }

    @ContractTest(value = AccountContract.class, bean = "withHiddenFee", expectViolation = true)
    void contractDetectsHiddenFee() {}

    @Test void brokenPostconditionRollsBackDatabase() {
        assertThatThrownBy(() -> withHiddenFee.transfer("A", "B", 60)).isInstanceOf(ContractViolation.class);
        assertThat(service.balance("A")).isEqualTo(100);
        assertThat(service.balance("B")).isEqualTo(50);
    }
}

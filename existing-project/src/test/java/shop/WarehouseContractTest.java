package shop;

import static org.assertj.core.api.Assertions.*;

import io.github.arnold1307.rulewright.ContractViolation;
import io.github.arnold1307.rulewright.test.*;
import org.junit.jupiter.api.*;
import java.util.stream.IntStream;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest
@TestValues({"X1", "X2"})
class WarehouseContractTest {
    @Autowired ArticleRepository articles;
    @Autowired OrderService orders;

    @BeforeEach void data() {
        articles.save(new Article("X1", 80));
        articles.save(new Article("X2", 100));
    }

    @ContractApproval(WarehouseContract.class)
    void contractIsApproved() {}

    @ContractTest(WarehouseContract.class)
    void warehouseKeepsContract() {}

    /** New version with an off-by-one bug: refuses to withdraw the last item. */
    @TestConfiguration static class NewVersions {
        @Bean(defaultCandidate = false) WarehouseContract newVersion(ArticleRepository r) {
            return new WarehouseContract() {
                public int stock(String n) { return r.findById(n).orElseThrow().getStock(); }
                public int withdraw(String n, int quantity) {
                    Article a = r.findById(n).orElseThrow();
                    if (a.getStock() <= quantity) throw new IllegalStateException("not enough");
                    a.setStock(a.getStock() - quantity);
                    return a.getStock();
                }
            };
        }
        @Bean(defaultCandidate = false) WarehouseContract sameVersion(ArticleRepository r) { return new WarehouseService(r); }
    }

    @ComparisonTest(value = WarehouseContract.class, baseline = "warehouseService", candidate = "sameVersion")
    void sameVersionBehavesTheSame() {}

    @Test void comparisonFindsBoundaryBugInNewVersion(@Autowired @Qualifier("warehouseService") WarehouseContract baseline,
            @Autowired @Qualifier("newVersion") WarehouseContract candidate, @Autowired PlatformTransactionManager tm) {
        // Valid quantities only (1 to 80): differences for invalid input do not matter here.
        var quantities = IntStream.rangeClosed(1, 80).boxed().toArray(Integer[]::new);
        assertThatThrownBy(() -> Comparison.of(WarehouseContract.class, () -> baseline, () -> candidate)
                .with(String.class, "X1", "X2").with(Integer.class, quantities).withRollback(tm).verify())
                .hasMessageContaining("withdraw[X1, 80]");
    }

    @Test void contractAppliesThroughExistingCallers() {
        assertThat(orders.order("X1", 5)).isEqualTo(75);
        assertThatThrownBy(() -> orders.order("X1", 500)).isInstanceOf(ContractViolation.class);
    }
}

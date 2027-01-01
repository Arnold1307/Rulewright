package shop;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@SpringBootTest(properties = "rulewright.mode=log")
@ExtendWith(OutputCaptureExtension.class)
class LogModeTest {
    @Autowired ArticleRepository articles;
    @Autowired OrderService orders;

    @Test void violationIsOnlyLogged(CapturedOutput output) {
        articles.save(new Article("P", 1));
        assertThat(orders.order("P", 3)).isEqualTo(-2);
        assertThat(output).contains("PRECONDITION violated in WarehouseContract.withdraw");
    }
}

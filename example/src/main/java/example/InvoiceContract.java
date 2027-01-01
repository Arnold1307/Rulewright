package example;

import io.github.arnold1307.rulewright.*;
import java.math.BigDecimal;
import java.util.List;

/** Splits an invoice amount into installments. Pure business logic without a database. */
public interface InvoiceContract {
    @ThrowsWhen(id = "INV-1", text = "At least one installment", when = "#installments < 1", exception = IllegalArgumentException.class)
    @ThrowsWhen(id = "INV-2", text = "No negative amount", when = "#amount < 0", exception = IllegalArgumentException.class)
    @Rule(id = "INV-3", text = "The installments add up to exactly the amount", holds = "#sum(#result) == #amount")
    @Rule(id = "INV-4", text = "As many installments as requested", holds = "#result.size() == #installments")
    @Rule(id = "INV-5", text = "Installments differ by at most one cent",
           holds = "#max(#result) - #min(#result) <= 0.01")
    @Modifies({})
    List<BigDecimal> split(BigDecimal amount, int installments);
}

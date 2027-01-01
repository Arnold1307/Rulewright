package example;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class InvoiceService implements InvoiceContract {
    private static final BigDecimal CENT = new BigDecimal("0.01");

    @Override
    public List<BigDecimal> split(BigDecimal amount, int installments) {
        if (installments < 1) throw new IllegalArgumentException("At least one installment");
        if (amount.signum() < 0) throw new IllegalArgumentException("Amount must not be negative");
        BigDecimal base = amount.divide(BigDecimal.valueOf(installments), 2, RoundingMode.DOWN);
        BigDecimal rest = amount.subtract(base.multiply(BigDecimal.valueOf(installments)));
        List<BigDecimal> result = new ArrayList<>();
        for (int i = 0; i < installments; i++) {
            boolean extra = rest.signum() > 0;
            result.add(extra ? base.add(CENT) : base);
            if (extra) rest = rest.subtract(CENT);
        }
        return result;
    }
}

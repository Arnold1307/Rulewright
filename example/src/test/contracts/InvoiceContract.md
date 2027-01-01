# Contract InvoiceContract

## split(BigDecimal amount, int installments): List

- INV-1 At least one installment: `IllegalArgumentException` when `#installments < 1`
- INV-2 No negative amount: `IllegalArgumentException` when `#amount < 0`
- INV-3 The installments add up to exactly the amount: `#sum(#result) == #amount`
- INV-4 As many installments as requested: `#result.size() == #installments`
- INV-5 Installments differ by at most one cent: `#max(#result) - #min(#result) <= 0.01`
- Changes no table

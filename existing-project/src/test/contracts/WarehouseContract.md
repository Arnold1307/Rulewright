# Contract WarehouseContract

## stock(String sku): int

- No contract of its own

## withdraw(String sku, int quantity): int

- Requires: `#quantity > 0`
- Requires: `stock(#sku) >= #quantity`
- Ensures: `stock(#sku) == old(stock(#sku)) - #quantity`
- Ensures: `#result == stock(#sku)`

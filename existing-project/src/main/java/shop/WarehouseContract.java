package shop;

import io.github.arnold1307.rulewright.*;

/** New: describes what the existing service must do. */
public interface WarehouseContract {
    int stock(String sku);

    @Requires({"#quantity > 0", "stock(#sku) >= #quantity"})
    @Ensures(old = "stock(#sku)", value = {"stock(#sku) == #old[0] - #quantity", "#result == stock(#sku)"})
    int withdraw(String sku, int quantity);
}

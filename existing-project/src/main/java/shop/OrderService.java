package shop;

import org.springframework.stereotype.Component;

/** Existing caller: still injects the concrete class. */
@Component
public class OrderService {
    private final WarehouseService warehouse;
    public OrderService(WarehouseService warehouse) { this.warehouse = warehouse; }
    public int order(String sku, int quantity) { return warehouse.withdraw(sku, quantity); }
}

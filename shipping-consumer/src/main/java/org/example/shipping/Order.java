package org.example.shipping;

import java.math.BigDecimal;
import java.util.List;

/**
 * An order as shipping sees it: only the fields it uses (tolerant reader). Any other field orders-api returns is
 * ignored, so the contract only pins what this consumer really needs.
 */
public record Order(long id, long customerId, OrderStatus status, BigDecimal total, List<OrderItem> items) {

    public Order {
        items = items == null ? List.of() : List.copyOf(items);
    }
}

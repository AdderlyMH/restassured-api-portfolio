package org.example.shipping;

/** The parts of an order line that shipping needs to pick and pack. */
public record OrderItem(long productId, String sku, int quantity) {
}

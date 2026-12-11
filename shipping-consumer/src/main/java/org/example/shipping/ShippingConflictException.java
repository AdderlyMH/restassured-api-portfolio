package org.example.shipping;

/** orders-api answered 409: the order cannot be shipped from its current status. */
public class ShippingConflictException extends OrdersApiException {

    private final long orderId;
    private final OrderStatus currentStatus;

    public ShippingConflictException(long orderId, OrderStatus currentStatus, String detail) {
        super(409, "Order %d cannot be shipped (current status %s): %s".formatted(orderId, currentStatus, detail));
        this.orderId = orderId;
        this.currentStatus = currentStatus;
    }

    public long orderId() {
        return orderId;
    }

    /** The status the order is in, from the problem body's {@code currentStatus}; null if absent. */
    public OrderStatus currentStatus() {
        return currentStatus;
    }
}

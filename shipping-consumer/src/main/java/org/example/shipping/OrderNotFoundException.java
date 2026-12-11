package org.example.shipping;

/** orders-api answered 404: the order does not exist (or is not visible to the shipping user). */
public class OrderNotFoundException extends OrdersApiException {

    private final long orderId;

    public OrderNotFoundException(long orderId, String detail) {
        super(404, "Order %d not found: %s".formatted(orderId, detail));
        this.orderId = orderId;
    }

    public long orderId() {
        return orderId;
    }
}

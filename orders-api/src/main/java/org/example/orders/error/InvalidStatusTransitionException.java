package org.example.orders.error;

import org.example.orders.domain.OrderStatus;

public class InvalidStatusTransitionException extends RuntimeException {

    private final OrderStatus from;
    private final OrderStatus to;

    public InvalidStatusTransitionException(Long orderId, OrderStatus from, OrderStatus to) {
        super("Order %d cannot change status from %s to %s".formatted(orderId, from, to));
        this.from = from;
        this.to = to;
    }

    public OrderStatus getFrom() {
        return from;
    }

    public OrderStatus getTo() {
        return to;
    }
}

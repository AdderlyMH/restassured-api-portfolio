package org.example.orders.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Order lifecycle. Valid transitions: CREATED -> PAID -> SHIPPED, and CREATED|PAID -> CANCELLED.
 */
public enum OrderStatus {
    CREATED,
    PAID,
    SHIPPED,
    CANCELLED;

    public Set<OrderStatus> allowedTargets() {
        return switch (this) {
            case CREATED -> EnumSet.of(PAID, CANCELLED);
            case PAID -> EnumSet.of(SHIPPED, CANCELLED);
            case SHIPPED, CANCELLED -> EnumSet.noneOf(OrderStatus.class);
        };
    }

    public boolean canTransitionTo(OrderStatus target) {
        return allowedTargets().contains(target);
    }
}

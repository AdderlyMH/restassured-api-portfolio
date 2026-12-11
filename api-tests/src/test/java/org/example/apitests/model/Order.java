package org.example.apitests.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record Order(Long id, Long customerId, OrderStatus status, BigDecimal total, List<OrderItem> items,
                    Instant createdAt, Instant updatedAt) {
}

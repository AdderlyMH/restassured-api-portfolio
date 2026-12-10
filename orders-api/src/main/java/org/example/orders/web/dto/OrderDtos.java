package org.example.orders.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.example.orders.domain.Order;
import org.example.orders.domain.OrderItem;
import org.example.orders.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class OrderDtos {

    private OrderDtos() {
    }

    /**
     * @param customerId required for admins; customers may omit it (their own profile is used)
     */
    public record CreateOrderRequest(
            @Positive Long customerId,
            @NotEmpty @Size(max = 50) List<@NotNull @Valid OrderItemRequest> items) {
    }

    public record OrderItemRequest(
            @NotNull @Positive Long productId,
            @NotNull @Positive @Max(1000) Integer quantity) {
    }

    public record UpdateOrderStatusRequest(@NotNull OrderStatus status) {
    }

    public record OrderItemResponse(Long productId, String sku, String productName, int quantity,
                                    BigDecimal unitPrice, BigDecimal lineTotal) {

        public static OrderItemResponse from(OrderItem item) {
            return new OrderItemResponse(item.getProduct().getId(), item.getProduct().getSku(),
                    item.getProduct().getName(), item.getQuantity(), item.getUnitPrice(), item.getLineTotal());
        }
    }

    public record OrderResponse(Long id, Long customerId, OrderStatus status, BigDecimal total,
                                List<OrderItemResponse> items, Instant createdAt, Instant updatedAt) {

        public static OrderResponse from(Order order) {
            return new OrderResponse(order.getId(), order.getCustomer().getId(), order.getStatus(), order.getTotal(),
                    order.getItems().stream().map(OrderItemResponse::from).toList(),
                    order.getCreatedAt(), order.getUpdatedAt());
        }
    }
}

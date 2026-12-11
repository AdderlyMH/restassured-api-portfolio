package org.example.apitests.model;

import java.util.List;

/**
 * RFC 9457 problem detail plus the extension members orders-api adds for some problem types
 * (all null when absent).
 *
 * @param errors             validation-error: one entry per invalid field, sorted by field
 * @param productId          insufficient-stock
 * @param requested          insufficient-stock
 * @param available          insufficient-stock
 * @param currentStatus      invalid-status-transition
 * @param requestedStatus    invalid-status-transition
 * @param allowedTransitions invalid-status-transition
 */
public record Problem(String type, String title, Integer status, String detail, String instance,
                      List<FieldError> errors,
                      Long productId, Integer requested, Integer available,
                      OrderStatus currentStatus, OrderStatus requestedStatus,
                      List<OrderStatus> allowedTransitions) {
}

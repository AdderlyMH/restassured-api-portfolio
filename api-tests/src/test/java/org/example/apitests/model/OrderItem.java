package org.example.apitests.model;

import java.math.BigDecimal;

public record OrderItem(Long productId, String sku, String productName, int quantity, BigDecimal unitPrice,
                        BigDecimal lineTotal) {
}

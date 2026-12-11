package org.example.apitests.model;

import java.math.BigDecimal;
import java.time.Instant;

public record Product(Long id, String sku, String name, BigDecimal price, int stock, Instant createdAt) {
}

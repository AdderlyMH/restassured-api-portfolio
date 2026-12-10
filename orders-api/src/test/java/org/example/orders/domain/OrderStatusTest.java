package org.example.orders.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    @ParameterizedTest(name = "{0} -> {1} allowed={2}")
    @CsvSource({
            "CREATED,   PAID,      true",
            "CREATED,   CANCELLED, true",
            "CREATED,   SHIPPED,   false",
            "CREATED,   CREATED,   false",
            "PAID,      SHIPPED,   true",
            "PAID,      CANCELLED, true",
            "PAID,      CREATED,   false",
            "SHIPPED,   CANCELLED, false",
            "SHIPPED,   PAID,      false",
            "CANCELLED, CREATED,   false",
            "CANCELLED, PAID,      false"
    })
    void transitions(OrderStatus from, OrderStatus to, boolean allowed) {
        assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
    }
}

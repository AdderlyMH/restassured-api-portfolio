package org.example.orders;

import org.example.orders.domain.Customer;
import org.example.orders.domain.Order;
import org.example.orders.domain.OrderStatus;
import org.example.orders.domain.Product;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;

/** Builders for entities with ids/timestamps set, for unit tests that do not touch a database. */
public final class TestData {

    private TestData() {
    }

    public static Customer customer(long id, String username) {
        Customer customer = new Customer("Customer " + id, "c" + id + "@example.com", username);
        ReflectionTestUtils.setField(customer, "id", id);
        ReflectionTestUtils.setField(customer, "createdAt", Instant.parse("2026-01-01T00:00:00Z"));
        return customer;
    }

    public static Product product(long id, String price, int stock) {
        Product product = new Product("SKU-" + id, "Product " + id, new BigDecimal(price), stock);
        ReflectionTestUtils.setField(product, "id", id);
        ReflectionTestUtils.setField(product, "createdAt", Instant.parse("2026-01-01T00:00:00Z"));
        return product;
    }

    public static Order order(long id, Customer customer, OrderStatus status, Object... productAndQuantity) {
        Order order = new Order(customer);
        for (int i = 0; i < productAndQuantity.length; i += 2) {
            order.addItem((Product) productAndQuantity[i], (Integer) productAndQuantity[i + 1]);
        }
        ReflectionTestUtils.setField(order, "id", id);
        ReflectionTestUtils.setField(order, "status", status);
        ReflectionTestUtils.setField(order, "createdAt", Instant.parse("2026-01-02T00:00:00Z"));
        ReflectionTestUtils.setField(order, "updatedAt", Instant.parse("2026-01-02T00:00:00Z"));
        return order;
    }
}

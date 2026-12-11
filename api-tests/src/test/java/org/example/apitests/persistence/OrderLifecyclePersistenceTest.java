package org.example.apitests.persistence;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import org.example.apitests.model.Customer;
import org.example.apitests.model.Order;
import org.example.apitests.model.Product;
import org.example.apitests.support.ApiTest;
import org.example.apitests.support.Db;
import org.example.apitests.support.Db.OrderRow;
import org.example.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.example.apitests.model.OrderStatus.CANCELLED;
import static org.example.apitests.model.OrderStatus.CREATED;
import static org.example.apitests.model.OrderStatus.PAID;
import static org.example.apitests.model.OrderStatus.SHIPPED;
import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.problem;
import static org.example.apitests.support.Specs.success;

@ApiTest
@Tag("db")
@Epic("orders-api")
@Feature("Persistence: order lifecycle")
@DisplayName("Persistence: order status changes")
class OrderLifecyclePersistenceTest {

    private static final int STOCK = 10;
    private static final int QUANTITY = 4;

    private record Fixture(Product product, Order order) {
    }

    /** A fresh customer and product, and one CREATED order of QUANTITY on it (version 0). */
    private static Fixture newOrder() {
        Customer customer = TestData.customer().create();
        Product product = TestData.product().stock(STOCK).create();
        Order order = TestData.order().customerId(customer.id()).item(product.id(), QUANTITY).createAs(asAdmin());
        assertThat(Db.order(order.id()).version()).isZero();
        assertThat(Db.stockOf(product.id())).isEqualTo(STOCK - QUANTITY);
        return new Fixture(product, order);
    }

    @Test
    @Tag("smoke")
    @DisplayName("Cancelling a CREATED order stores CANCELLED, bumps the version and restores stock")
    void cancelFromCreated() {
        Fixture f = newOrder();

        asAdmin().post("/orders/{id}/cancel", f.order().id()).then().spec(success(200));

        OrderRow row = Db.order(f.order().id());
        assertThat(row.status()).isEqualTo(CANCELLED);
        assertThat(row.version()).isEqualTo(1);
        assertThat(row.updatedAt()).isAfter(row.createdAt());
        assertThat(Db.stockOf(f.product().id())).isEqualTo(STOCK);
    }

    @Test
    @Tag("regression")
    @DisplayName("Cancelling a PAID order stores CANCELLED, bumps the version again and restores stock")
    void cancelFromPaid() {
        Fixture f = newOrder();
        TestData.changeStatus(f.order().id(), "PAID");
        assertThat(Db.order(f.order().id()).version()).isEqualTo(1);

        asAdmin().post("/orders/{id}/cancel", f.order().id()).then().spec(success(200));

        OrderRow row = Db.order(f.order().id());
        assertThat(row.status()).isEqualTo(CANCELLED);
        assertThat(row.version()).isEqualTo(2);
        assertThat(row.updatedAt()).isAfter(row.createdAt());
        assertThat(Db.stockOf(f.product().id())).isEqualTo(STOCK);
    }

    @Test
    @Tag("regression")
    @DisplayName("PATCH status CREATED -> PAID -> SHIPPED stores each status with the version incremented")
    void patchStatusFlow() {
        Fixture f = newOrder();
        assertThat(Db.order(f.order().id()).status()).isEqualTo(CREATED);

        TestData.changeStatus(f.order().id(), "PAID");
        OrderRow paid = Db.order(f.order().id());
        assertThat(paid.status()).isEqualTo(PAID);
        assertThat(paid.version()).isEqualTo(1);

        TestData.changeStatus(f.order().id(), "SHIPPED");
        OrderRow shipped = Db.order(f.order().id());
        assertThat(shipped.status()).isEqualTo(SHIPPED);
        assertThat(shipped.version()).isEqualTo(2);
        assertThat(shipped.updatedAt()).isAfterOrEqualTo(paid.updatedAt());
        // Paying and shipping never touch stock
        assertThat(Db.stockOf(f.product().id())).isEqualTo(STOCK - QUANTITY);
    }

    @Test
    @Tag("regression")
    @DisplayName("An invalid transition (SHIPPED -> PAID) returns 409 and leaves status and version unchanged")
    void invalidTransitionChangesNothing() {
        Fixture f = newOrder();
        TestData.changeStatus(f.order().id(), "PAID");
        TestData.changeStatus(f.order().id(), "SHIPPED");
        OrderRow before = Db.order(f.order().id());

        String path = "/orders/" + f.order().id() + "/status";
        asAdmin().body(Map.of("status", "PAID"))
                .patch(path)
                .then().spec(problem(409, "invalid-status-transition", "Invalid status transition", path));

        OrderRow after = Db.order(f.order().id());
        assertThat(after.status()).isEqualTo(SHIPPED);
        assertThat(after.version()).isEqualTo(before.version()).isEqualTo(2);
        assertThat(after).isEqualTo(before);
        assertThat(Db.stockOf(f.product().id())).isEqualTo(STOCK - QUANTITY);
    }
}

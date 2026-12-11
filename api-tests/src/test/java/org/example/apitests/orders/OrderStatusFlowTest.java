package org.example.apitests.orders;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import org.example.apitests.model.Order;
import org.example.apitests.model.OrderStatus;
import org.example.apitests.model.Problem;
import org.example.apitests.model.Product;
import org.example.apitests.support.ApiTest;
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
import static org.example.apitests.support.Schemas.ORDER;
import static org.example.apitests.support.Schemas.PROBLEM;
import static org.example.apitests.support.Schemas.matches;
import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.asAlice;
import static org.example.apitests.support.Specs.forbidden;
import static org.example.apitests.support.Specs.notFound;
import static org.example.apitests.support.Specs.problem;
import static org.example.apitests.support.Specs.success;
import static org.example.apitests.support.Specs.validationError;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;

@ApiTest
@Epic("orders-api")
@Feature("Order lifecycle")
@DisplayName("Orders API: status flow")
class OrderStatusFlowTest {

    private static final int STOCK = 10;
    private static final int QUANTITY = 4;

    private record Fixture(Product product, Order order) {
    }

    /** A fresh product with known stock and one alice order on it (stock is then STOCK - QUANTITY). */
    private static Fixture newOrder() {
        Product product = TestData.product().stock(STOCK).create();
        Order order = TestData.order().item(product.id(), QUANTITY).createAs(asAlice());
        assertThat(TestData.stockOf(product.id())).isEqualTo(STOCK - QUANTITY);
        return new Fixture(product, order);
    }

    @Test
    @Tag("smoke")
    @DisplayName("PATCH /orders/{id}/status as admin moves CREATED -> PAID -> SHIPPED")
    void createdPaidShipped() {
        Fixture f = newOrder();

        Order paid = asAdmin().body(Map.of("status", "PAID"))
                .patch("/orders/{id}/status", f.order().id())
                .then().spec(success(200))
                .body(matches(ORDER))
                .extract().as(Order.class);
        assertThat(paid.status()).isEqualTo(PAID);
        assertThat(paid.updatedAt()).isAfterOrEqualTo(f.order().updatedAt());

        Order shipped = TestData.changeStatus(f.order().id(), "SHIPPED");
        assertThat(shipped.status()).isEqualTo(SHIPPED);
        assertThat(shipped.total()).isEqualTo(f.order().total());

        asAlice().get("/orders/{id}", f.order().id())
                .then().spec(success(200))
                .body("status", equalTo("SHIPPED"));
        // Shipping does not touch stock
        assertThat(TestData.stockOf(f.product().id())).isEqualTo(STOCK - QUANTITY);
    }

    @Test
    @Tag("smoke")
    @DisplayName("POST /orders/{id}/cancel by the owner cancels a CREATED order and restores stock")
    void cancelFromCreatedRestoresStock() {
        Fixture f = newOrder();

        Order cancelled = asAlice().post("/orders/{id}/cancel", f.order().id())
                .then().spec(success(200))
                .body(matches(ORDER))
                .extract().as(Order.class);

        assertThat(cancelled.status()).isEqualTo(CANCELLED);
        assertThat(TestData.stockOf(f.product().id())).isEqualTo(STOCK);
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders/{id}/cancel as admin cancels a PAID order and restores stock")
    void cancelFromPaidRestoresStock() {
        Fixture f = newOrder();
        TestData.changeStatus(f.order().id(), "PAID");

        asAdmin().post("/orders/{id}/cancel", f.order().id())
                .then().spec(success(200))
                .body("status", equalTo("CANCELLED"));

        assertThat(TestData.stockOf(f.product().id())).isEqualTo(STOCK);
    }

    @Test
    @Tag("regression")
    @DisplayName("PATCH status CANCELLED as admin restores stock too")
    void patchCancelledRestoresStock() {
        Fixture f = newOrder();

        assertThat(TestData.changeStatus(f.order().id(), "CANCELLED").status()).isEqualTo(CANCELLED);
        assertThat(TestData.stockOf(f.product().id())).isEqualTo(STOCK);
    }

    @Test
    @Tag("regression")
    @DisplayName("A SHIPPED order cannot be cancelled: 409 with no allowed transitions, stock unchanged")
    void shippedCannotBeCancelled() {
        Fixture f = newOrder();
        TestData.changeStatus(f.order().id(), "PAID");
        TestData.changeStatus(f.order().id(), "SHIPPED");
        String path = "/orders/" + f.order().id() + "/cancel";

        Problem problem = asAlice().post(path)
                .then().spec(problem(409, "invalid-status-transition", "Invalid status transition", path))
                .body(matches(PROBLEM))
                .extract().as(Problem.class);

        assertThat(problem.currentStatus()).isEqualTo(SHIPPED);
        assertThat(problem.requestedStatus()).isEqualTo(CANCELLED);
        assertThat(problem.allowedTransitions()).isEmpty();
        assertThat(problem.detail()).isEqualTo("Order %d cannot change status from SHIPPED to CANCELLED"
                .formatted(f.order().id()));
        assertThat(TestData.stockOf(f.product().id())).isEqualTo(STOCK - QUANTITY);
    }

    @Test
    @Tag("regression")
    @DisplayName("PATCH CREATED -> SHIPPED returns 409 listing the allowed transitions")
    void createdCannotBeShipped() {
        Fixture f = newOrder();
        String path = "/orders/" + f.order().id() + "/status";

        Problem problem = asAdmin().body(Map.of("status", "SHIPPED"))
                .patch(path)
                .then().spec(problem(409, "invalid-status-transition", "Invalid status transition", path))
                .body(matches(PROBLEM))
                .extract().as(Problem.class);

        assertThat(problem.currentStatus()).isEqualTo(CREATED);
        assertThat(problem.requestedStatus()).isEqualTo(SHIPPED);
        assertThat(problem.allowedTransitions()).containsExactlyInAnyOrder(PAID, CANCELLED);
    }

    @Test
    @Tag("regression")
    @DisplayName("A CANCELLED order is final: PATCH to PAID returns 409")
    void cancelledIsFinal() {
        Fixture f = newOrder();
        asAlice().post("/orders/{id}/cancel", f.order().id()).then().spec(success(200));
        String path = "/orders/" + f.order().id() + "/status";

        Problem problem = asAdmin().body(Map.of("status", "PAID"))
                .patch(path)
                .then().spec(problem(409, "invalid-status-transition", "Invalid status transition", path))
                .extract().as(Problem.class);

        assertThat(problem.currentStatus()).isEqualTo(CANCELLED);
        assertThat(problem.requestedStatus()).isEqualTo(PAID);
        assertThat(problem.allowedTransitions()).isEmpty();
        // Cancelling twice must not restore stock twice
        assertThat(TestData.stockOf(f.product().id())).isEqualTo(STOCK);
    }

    @Test
    @Tag("regression")
    @DisplayName("PATCH /orders/{id}/status as alice returns 403 and leaves the order unchanged")
    void aliceCannotChangeStatus() {
        Fixture f = newOrder();
        String path = "/orders/" + f.order().id() + "/status";

        asAlice().body(Map.of("status", "PAID"))
                .patch(path)
                .then().spec(forbidden(path))
                .body(matches(PROBLEM));

        assertThat(asAdmin().get("/orders/{id}", f.order().id())
                .then().spec(success(200)).extract().as(Order.class).status())
                .isEqualTo(OrderStatus.CREATED);
    }

    @Test
    @Tag("regression")
    @DisplayName("PATCH /orders/{id}/status without a status returns 400 validation-error")
    void statusIsRequired() {
        Fixture f = newOrder();
        String path = "/orders/" + f.order().id() + "/status";

        asAdmin().body(Map.of())
                .patch(path)
                .then().spec(validationError(path))
                .body("errors.field", contains("status"))
                .body("errors.message", contains("must not be null"));
    }

    @Test
    @Tag("regression")
    @DisplayName("PATCH /orders/{id}/status with an unknown status returns 400")
    void unknownStatusValue() {
        Fixture f = newOrder();

        // Built by Spring MVC itself (unreadable body): status, title and detail, no type/instance
        asAdmin().body(Map.of("status", "LOST"))
                .patch("/orders/{id}/status", f.order().id())
                .then().spec(problem(400))
                .body("title", equalTo("Bad Request"));
    }

    @Test
    @Tag("regression")
    @DisplayName("PATCH /orders/{id}/status with an unknown id returns 404")
    void patchUnknownOrder() {
        String path = "/orders/" + Long.MAX_VALUE + "/status";
        asAdmin().body(Map.of("status", "PAID"))
                .patch(path)
                .then().spec(notFound(path));
    }
}

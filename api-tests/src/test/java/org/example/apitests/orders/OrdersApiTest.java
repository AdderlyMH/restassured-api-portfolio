package org.example.apitests.orders;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.restassured.response.Response;
import org.example.apitests.model.Customer;
import org.example.apitests.model.FieldError;
import org.example.apitests.model.Order;
import org.example.apitests.model.OrderItem;
import org.example.apitests.model.OrderStatus;
import org.example.apitests.model.Problem;
import org.example.apitests.model.Product;
import org.example.apitests.support.ApiTest;
import org.example.apitests.support.SeedData;
import org.example.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.example.apitests.support.Schemas.ORDER;
import static org.example.apitests.support.Schemas.PROBLEM;
import static org.example.apitests.support.Schemas.matches;
import static org.example.apitests.support.Specs.anonymous;
import static org.example.apitests.support.Specs.as;
import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.asAlice;
import static org.example.apitests.support.Specs.forbidden;
import static org.example.apitests.support.Specs.notFound;
import static org.example.apitests.support.Specs.problem;
import static org.example.apitests.support.Specs.success;
import static org.example.apitests.support.Specs.unauthorized;
import static org.example.apitests.support.Specs.validationError;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.params.provider.Arguments.arguments;

@ApiTest
@Epic("orders-api")
@Feature("Orders")
@DisplayName("Orders API: create, read, ownership")
class OrdersApiTest {

    @Test
    @Tag("smoke")
    @DisplayName("POST /orders as alice creates an order for her, computes totals and decrements stock")
    void aliceCreatesOrder() {
        Product keyboard = TestData.product().price("49.90").stock(10).create();
        Product cable = TestData.product().price("7.25").stock(5).create();

        Response response = asAlice()
                .body(TestData.order().item(keyboard.id(), 2).item(cable.id(), 3).body())
                .post("/orders");
        Order order = response.then().spec(success(201))
                .body(matches(ORDER))
                .body("total", equalTo(new BigDecimal("121.55")))
                .extract().as(Order.class);

        assertThat(response.header("Location")).endsWith("/orders/" + order.id());
        assertThat(order.customerId()).isEqualTo(SeedData.aliceCustomerId());
        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(order.total()).isEqualTo(new BigDecimal("121.55"));
        assertThat(order.items()).containsExactlyInAnyOrder(
                new OrderItem(keyboard.id(), keyboard.sku(), keyboard.name(), 2, new BigDecimal("49.90"),
                        new BigDecimal("99.80")),
                new OrderItem(cable.id(), cable.sku(), cable.name(), 3, new BigDecimal("7.25"),
                        new BigDecimal("21.75")));
        assertThat(TestData.stockOf(keyboard.id())).isEqualTo(8);
        assertThat(TestData.stockOf(cable.id())).isEqualTo(2);
    }

    @Test
    @Tag("smoke")
    @DisplayName("POST /orders as admin creates an order for the given customer")
    void adminCreatesOrderForCustomer() {
        Customer customer = TestData.customer().create();
        Product product = TestData.product().price("15.00").stock(4).create();

        Order order = TestData.order().customerId(customer.id()).item(product.id(), 4).createAs(asAdmin());

        assertThat(order.customerId()).isEqualTo(customer.id());
        assertThat(order.total()).isEqualTo(new BigDecimal("60.00"));
        assertThat(TestData.stockOf(product.id())).isZero();
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders merges duplicate product lines into one item")
    void duplicateLinesAreMerged() {
        Product product = TestData.product().price("2.50").stock(10).create();

        Order order = TestData.order().item(product.id(), 1).item(product.id(), 2).createAs(asAlice());

        assertThat(order.items()).singleElement()
                .satisfies(item -> {
                    assertThat(item.quantity()).isEqualTo(3);
                    assertThat(item.lineTotal()).isEqualTo(new BigDecimal("7.50"));
                });
        assertThat(TestData.stockOf(product.id())).isEqualTo(7);
    }

    @Test
    @Tag("smoke")
    @DisplayName("GET /orders/{id} returns alice's own order to her and to admin")
    void getOrderById() {
        Product product = TestData.product().stock(2).create();
        Order created = TestData.order().item(product.id(), 1).createAs(asAlice());

        Order asAlice = asAlice().get("/orders/{id}", created.id())
                .then().spec(success(200))
                .body(matches(ORDER))
                .extract().as(Order.class);
        Order asAdmin = asAdmin().get("/orders/{id}", created.id())
                .then().spec(success(200))
                .extract().as(Order.class);

        assertThat(asAlice).usingRecursiveComparison().ignoringFields("createdAt", "updatedAt").isEqualTo(created);
        assertThat(asAdmin).isEqualTo(asAlice);
    }

    static Stream<Arguments> invalidOrders() {
        Supplier<TestData.OrderBuilder> order = TestData::order;
        return Stream.of(
                arguments("missing items", order.get().noItems(), "items", "must not be empty"),
                arguments("empty items", order.get(), "items", "must not be empty"),
                arguments("quantity 0", order.get().item(1L, 0), "items[0].quantity", "must be greater than 0"),
                arguments("quantity over 1000", order.get().item(1L, 1001), "items[0].quantity",
                        "must be less than or equal to 1000"),
                arguments("missing quantity", order.get().item(1L, null), "items[0].quantity",
                        "must not be null"),
                arguments("missing productId", order.get().item(null, 1), "items[0].productId",
                        "must not be null"),
                arguments("negative productId", order.get().item(-5L, 1), "items[0].productId",
                        "must be greater than 0"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidOrders")
    @Tag("regression")
    @DisplayName("POST /orders with an invalid body returns 400 validation-error")
    void invalidOrderIsRejected(String description, TestData.OrderBuilder order, String field, String message) {
        Problem problem = asAlice().body(order.body())
                .post("/orders")
                .then().spec(validationError("/orders"))
                .body(matches(PROBLEM))
                .extract().as(Problem.class);

        assertThat(problem.errors()).containsExactly(new FieldError(field, message));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders as admin without customerId returns 400 invalid-request")
    void adminMustNameCustomer() {
        Product product = TestData.product().create();

        asAdmin().body(TestData.order().item(product.id(), 1).body())
                .post("/orders")
                .then().spec(problem(400, "invalid-request", "Invalid request", "/orders"))
                .body("detail", equalTo("customerId is required when an administrator creates an order"));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders with an unknown product returns 404")
    void unknownProductInOrder() {
        asAlice().body(TestData.order().item(Long.MAX_VALUE, 1).body())
                .post("/orders")
                .then().spec(notFound("/orders"))
                .body("detail", equalTo("Product " + Long.MAX_VALUE + " not found"));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders beyond the stock returns 409 insufficient-stock and changes nothing")
    void insufficientStock() {
        Product plenty = TestData.product().stock(50).create();
        Product scarce = TestData.product().stock(2).create();

        Problem problem = asAlice()
                .body(TestData.order().item(plenty.id(), 5).item(scarce.id(), 3).body())
                .post("/orders")
                .then().spec(problem(409, "insufficient-stock", "Insufficient stock", "/orders"))
                .body(matches(PROBLEM))
                .extract().as(Problem.class);

        assertThat(problem.productId()).isEqualTo(scarce.id());
        assertThat(problem.requested()).isEqualTo(3);
        assertThat(problem.available()).isEqualTo(2);
        assertThat(problem.detail()).isEqualTo("Insufficient stock for product %d: requested 3, available 2"
                .formatted(scarce.id()));
        // All-or-nothing: no line was applied
        assertThat(TestData.stockOf(plenty.id())).isEqualTo(50);
        assertThat(TestData.stockOf(scarce.id())).isEqualTo(2);
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders as alice for another customer returns 403")
    void aliceCannotOrderForBob() {
        Product product = TestData.product().stock(1).create();

        asAlice().body(TestData.order().customerId(SeedData.bobCustomerId()).item(product.id(), 1).body())
                .post("/orders")
                .then().spec(forbidden("/orders"))
                .body("detail", equalTo("Customers can only create orders for themselves"));
        assertThat(TestData.stockOf(product.id())).isEqualTo(1);
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /orders/{id} of Bob's order as alice returns 404, not 403")
    void aliceCannotReadBobsOrder() {
        long bobsOrder = SeedData.bobsPaidOrderId();

        asAlice().get("/orders/{id}", bobsOrder)
                .then().spec(notFound("/orders/" + bobsOrder))
                .body(matches(PROBLEM))
                .body("detail", equalTo("Order " + bobsOrder + " not found"));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders/{id}/cancel of Bob's order as alice returns 404 and leaves it PAID")
    void aliceCannotCancelBobsOrder() {
        long bobsOrder = SeedData.bobsPaidOrderId();

        asAlice().post("/orders/{id}/cancel", bobsOrder)
                .then().spec(notFound("/orders/" + bobsOrder + "/cancel"));

        asAdmin().get("/orders/{id}", bobsOrder)
                .then().spec(success(200))
                .body("status", equalTo("PAID"))
                .body("customerId", equalTo((int) SeedData.bobCustomerId()));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /orders/{id} with an unknown id returns 404")
    void unknownOrder() {
        asAdmin().get("/orders/{id}", Long.MAX_VALUE)
                .then().spec(notFound("/orders/" + Long.MAX_VALUE));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders/{id}/cancel with an unknown id returns 404")
    void cancelUnknownOrder() {
        asAlice().post("/orders/{id}/cancel", Long.MAX_VALUE)
                .then().spec(notFound("/orders/" + Long.MAX_VALUE + "/cancel"));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders without credentials returns 401")
    void createWithoutCredentials() {
        anonymous().body(TestData.order().item(1L, 1).body())
                .post("/orders")
                .then().spec(unauthorized("/orders"))
                .body(matches(PROBLEM));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /orders with a wrong password returns 401")
    void listWithWrongPassword() {
        as("alice", "wrong").get("/orders")
                .then().spec(unauthorized("/orders"));
    }
}

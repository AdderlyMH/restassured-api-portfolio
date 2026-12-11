package org.example.shipping;

import au.com.dius.pact.consumer.MockServer;
import au.com.dius.pact.consumer.dsl.DslPart;
import au.com.dius.pact.consumer.dsl.LambdaDslObject;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.math.BigDecimal;

import static au.com.dius.pact.consumer.dsl.LambdaDsl.newJsonBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Consumer-driven contract of shipping-service with orders-api. Each test runs the real {@link OrdersClient}
 * against the Pact mock server; the interactions are written to
 * {@code target/pacts/shipping-service-orders-api.json}, which orders-api verifies.
 *
 * <p>Bodies use type/regex matchers only; exact values are limited to status codes, the order status values and
 * the problem type URIs. Shipping needs an ADMIN user, but the pact carries no real credentials: the
 * Authorization header is matched by regex and its example is {@code shipping:placeholder}; the provider test
 * replaces it with real credentials.
 */
@Tag("pact")
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = OrdersClientPactTest.PROVIDER, pactVersion = PactSpecVersion.V4)
class OrdersClientPactTest {

    static final String CONSUMER = "shipping-service";
    static final String PROVIDER = "orders-api";

    private static final String USERNAME = "shipping";
    private static final String PASSWORD = "placeholder";
    private static final String AUTH_REGEX = "Basic .+";
    /** Base64 of "shipping:placeholder": what the client really sends in these tests, never a real secret. */
    private static final String AUTH_EXAMPLE = "Basic c2hpcHBpbmc6cGxhY2Vob2xkZXI=";

    private static final String JSON = "application/json";
    private static final String JSON_REGEX = "application/json.*";
    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_JSON_REGEX = "application/problem\\+json.*";
    private static final String NOT_FOUND_TYPE = "https://api.example.org/problems/not-found";
    private static final String INVALID_TRANSITION_TYPE = "https://api.example.org/problems/invalid-status-transition";

    private static final int EXAMPLE_ORDER_ID = 1001;
    private static final long MISSING_ORDER_ID = 999999;

    // ---- a) PAID orders, first page ----

    @Pact(consumer = CONSUMER)
    V4Pact paidOrdersPage(PactDslWithProvider builder) {
        return builder
                .given("paid orders exist")
                .uponReceiving("a request for the first page of PAID orders")
                .method("GET")
                .path("/orders")
                .query("status=PAID")
                .matchQuery("page", "\\d+", "0")
                .matchQuery("size", "\\d+", "20")
                .matchHeader("Authorization", AUTH_REGEX, AUTH_EXAMPLE)
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", JSON_REGEX, JSON)
                .body(newJsonBody(page -> {
                    page.eachLike("content", order -> order(order, "PAID"));
                    page.integerType("page", 0);
                    page.integerType("size", 20);
                    page.integerType("totalElements", 1);
                }).build())
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "paidOrdersPage")
    void readsThePaidOrdersPage(MockServer mockServer) {
        OrderPage page = client(mockServer).paidOrders(0, 20);

        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.totalElements()).isPositive();
        assertThat(page.content()).isNotEmpty().allSatisfy(order -> {
            assertThat(order.status()).isEqualTo(OrderStatus.PAID);
            assertExampleOrder(order);
        });
    }

    // ---- b) one PAID order ----

    @Pact(consumer = CONSUMER)
    V4Pact paidOrder(PactDslWithProvider builder) {
        return builder
                .given("a PAID order exists")
                .uponReceiving("a request for a PAID order")
                .method("GET")
                .pathFromProviderState("/orders/${orderId}", "/orders/" + EXAMPLE_ORDER_ID)
                .matchHeader("Authorization", AUTH_REGEX, AUTH_EXAMPLE)
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", JSON_REGEX, JSON)
                .body(orderBody("PAID"))
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "paidOrder")
    void readsAPaidOrder(MockServer mockServer) {
        Order order = client(mockServer).order(EXAMPLE_ORDER_ID);

        assertThat(order.id()).isEqualTo(EXAMPLE_ORDER_ID);
        assertThat(order.status()).isEqualTo(OrderStatus.PAID);
        assertExampleOrder(order);
    }

    // ---- c) unknown order ----

    @Pact(consumer = CONSUMER)
    V4Pact missingOrder(PactDslWithProvider builder) {
        return builder
                .given("no order with id 999999 exists")
                .uponReceiving("a request for an order that does not exist")
                .method("GET")
                .path("/orders/" + MISSING_ORDER_ID)
                .matchHeader("Authorization", AUTH_REGEX, AUTH_EXAMPLE)
                .willRespondWith()
                .status(404)
                .matchHeader("Content-Type", PROBLEM_JSON_REGEX, PROBLEM_JSON)
                .body(newJsonBody(problem -> {
                    problem.stringValue("type", NOT_FOUND_TYPE);
                    problem.stringType("title", "Resource not found");
                    problem.numberValue("status", 404);
                }).build())
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "missingOrder")
    void reportsAMissingOrder(MockServer mockServer) {
        assertThatThrownBy(() -> client(mockServer).order(MISSING_ORDER_ID))
                .isInstanceOfSatisfying(OrderNotFoundException.class, e -> {
                    assertThat(e.orderId()).isEqualTo(MISSING_ORDER_ID);
                    assertThat(e.status()).isEqualTo(404);
                });
    }

    // ---- d) ship a PAID order ----

    @Pact(consumer = CONSUMER)
    V4Pact shipPaidOrder(PactDslWithProvider builder) {
        return builder
                .given("a PAID order exists")
                .uponReceiving("a request to mark a PAID order as SHIPPED")
                .method("PATCH")
                .pathFromProviderState("/orders/${orderId}/status", "/orders/" + EXAMPLE_ORDER_ID + "/status")
                .matchHeader("Authorization", AUTH_REGEX, AUTH_EXAMPLE)
                .matchHeader("Content-Type", JSON_REGEX, JSON)
                .body(shippedRequest())
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", JSON_REGEX, JSON)
                .body(orderBody("SHIPPED"))
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "shipPaidOrder")
    void shipsAPaidOrder(MockServer mockServer) {
        Order order = client(mockServer).markShipped(EXAMPLE_ORDER_ID);

        assertThat(order.id()).isEqualTo(EXAMPLE_ORDER_ID);
        assertThat(order.status()).isEqualTo(OrderStatus.SHIPPED);
        assertExampleOrder(order);
    }

    // ---- e) ship a CREATED (unpaid) order ----

    @Pact(consumer = CONSUMER)
    V4Pact shipCreatedOrder(PactDslWithProvider builder) {
        return builder
                .given("a CREATED order exists")
                .uponReceiving("a request to mark a CREATED order as SHIPPED")
                .method("PATCH")
                .pathFromProviderState("/orders/${orderId}/status", "/orders/" + EXAMPLE_ORDER_ID + "/status")
                .matchHeader("Authorization", AUTH_REGEX, AUTH_EXAMPLE)
                .matchHeader("Content-Type", JSON_REGEX, JSON)
                .body(shippedRequest())
                .willRespondWith()
                .status(409)
                .matchHeader("Content-Type", PROBLEM_JSON_REGEX, PROBLEM_JSON)
                .body(newJsonBody(problem -> {
                    problem.stringValue("type", INVALID_TRANSITION_TYPE);
                    problem.stringType("title", "Invalid status transition");
                    problem.numberValue("status", 409);
                    problem.stringValue("currentStatus", "CREATED");
                }).build())
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "shipCreatedOrder")
    void refusesToShipACreatedOrder(MockServer mockServer) {
        assertThatThrownBy(() -> client(mockServer).markShipped(EXAMPLE_ORDER_ID))
                .isInstanceOfSatisfying(ShippingConflictException.class, e -> {
                    assertThat(e.orderId()).isEqualTo(EXAMPLE_ORDER_ID);
                    assertThat(e.status()).isEqualTo(409);
                    assertThat(e.currentStatus()).isEqualTo(OrderStatus.CREATED);
                });
    }

    // ---- helpers ----

    private static OrdersClient client(MockServer mockServer) {
        return new OrdersClient(mockServer.getUrl(), USERNAME, PASSWORD);
    }

    private static DslPart orderBody(String status) {
        return newJsonBody(order -> order(order, status)).build();
    }

    /** The order fields shipping reads; status is the only exact value. */
    private static void order(LambdaDslObject order, String status) {
        order.integerType("id", EXAMPLE_ORDER_ID);
        order.integerType("customerId", 2);
        order.stringValue("status", status);
        // numberType, not decimalType: an amount such as 279.00 may be serialised as 279 or 279.0
        order.numberType("total", new BigDecimal("279.00"));
        order.eachLike("items", item -> {
            item.integerType("productId", 3);
            item.stringType("sku", "MN-027");
            item.integerType("quantity", 1);
        });
    }

    private static DslPart shippedRequest() {
        return newJsonBody(body -> body.stringValue("status", "SHIPPED")).build();
    }

    private static void assertExampleOrder(Order order) {
        assertThat(order.customerId()).isEqualTo(2L);
        assertThat(order.total()).isEqualByComparingTo("279.00");
        assertThat(order.items()).singleElement().satisfies(item -> {
            assertThat(item.productId()).isEqualTo(3L);
            assertThat(item.sku()).isEqualTo("MN-027");
            assertThat(item.quantity()).isEqualTo(1);
        });
    }
}

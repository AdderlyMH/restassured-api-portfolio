package org.example.apitests.persistence;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.restassured.response.Response;
import org.example.apitests.model.Customer;
import org.example.apitests.model.Order;
import org.example.apitests.model.Product;
import org.example.apitests.support.ApiTest;
import org.example.apitests.support.Db;
import org.example.apitests.support.Db.OrderItemRow;
import org.example.apitests.support.Db.OrderRow;
import org.example.apitests.support.SeedData;
import org.example.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;
import static org.example.apitests.model.OrderStatus.CREATED;
import static org.example.apitests.support.Specs.PROBLEM_BASE;
import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.asAlice;
import static org.example.apitests.support.Specs.problem;
import static org.example.apitests.support.Specs.success;

@ApiTest
@Tag("db")
@Epic("orders-api")
@Feature("Persistence: order creation")
@DisplayName("Persistence: creating orders")
class OrderCreationPersistenceTest {

    @Test
    @Tag("smoke")
    @DisplayName("POST /orders as admin writes the orders and order_item rows the response claims and decrements stock")
    void adminOrderMatchesRows() {
        Customer customer = TestData.customer().create();
        Product keyboard = TestData.product().price("19.99").stock(10).create();
        Product cable = TestData.product().price("5.25").stock(10).create();

        Order order = TestData.order().customerId(customer.id())
                .item(keyboard.id(), 2)
                .item(cable.id(), 3)
                .createAs(asAdmin());

        OrderRow row = Db.order(order.id());
        assertThat(row.customerId()).isEqualTo(customer.id());
        assertThat(row.status()).isEqualTo(CREATED);
        assertThat(row.version()).isZero();
        // 2 x 19.99 + 3 x 5.25 = 39.98 + 15.75
        assertThat(row.total()).isEqualByComparingTo(order.total()).isEqualByComparingTo("55.73");
        assertThat(row.total().scale()).isEqualTo(2);
        assertThat(Db.sumOfLines(order.id())).isEqualByComparingTo(row.total());

        assertThat(Db.orderItems(order.id()))
                .extracting(OrderItemRow::productId, OrderItemRow::quantity, OrderItemRow::unitPrice)
                .containsExactly(
                        tuple(keyboard.id(), 2, Db.product(keyboard.id()).price()),
                        tuple(cable.id(), 3, Db.product(cable.id()).price()))
                .containsExactlyElementsOf(order.items().stream()
                        .map(item -> tuple(item.productId(), item.quantity(), item.unitPrice()))
                        .toList());

        assertThat(Db.stockOf(keyboard.id())).isEqualTo(8);
        assertThat(Db.stockOf(cable.id())).isEqualTo(7);

        // PostgreSQL keeps microseconds; the POST response still has the entity's nanosecond Instant
        Order reread = asAdmin().get("/orders/{id}", order.id()).then().spec(success(200)).extract().as(Order.class);
        assertThat(reread.createdAt()).isEqualTo(row.createdAt());
        assertThat(reread.updatedAt()).isEqualTo(row.updatedAt());
        assertThat(order.createdAt()).isCloseTo(row.createdAt(), within(1, ChronoUnit.MICROS));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders as alice without customerId stores alice's customer row as the owner")
    void aliceOrderBelongsToAliceRow() {
        Product product = TestData.product().stock(5).create();

        Order order = TestData.order().item(product.id(), 1).createAs(asAlice());

        long aliceRowId = Db.customerIdByUsername("alice");
        assertThat(Db.order(order.id()).customerId())
                .isEqualTo(aliceRowId)
                .isEqualTo(order.customerId())
                .isEqualTo(SeedData.aliceCustomerId());
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders where only the second line is short returns 409 and writes nothing")
    void insufficientStockOnSecondLineWritesNothing() {
        Customer customer = TestData.customer().create();
        Product plenty = TestData.product().stock(5).create();
        Product scarce = TestData.product().stock(1).create();

        asAdmin().body(TestData.order().customerId(customer.id())
                        .item(plenty.id(), 2)
                        .item(scarce.id(), 3)
                        .body())
                .post("/orders")
                .then().spec(problem(409, "insufficient-stock", "Insufficient stock", "/orders"));

        assertThat(Db.countOrdersOfCustomer(customer.id())).isZero();
        assertThat(Db.countOrderItemsOfProduct(plenty.id())).isZero();
        assertThat(Db.stockOf(plenty.id())).isEqualTo(5);
        assertThat(Db.stockOf(scarce.id())).isEqualTo(1);
    }

    @Test
    @Tag("regression")
    @DisplayName("8 concurrent orders for a product with stock 3: exactly 3 succeed and stock never goes negative")
    void concurrentOrdersNeverOversell() throws Exception {
        int stock = 3;
        int buyers = 8;
        Customer customer = TestData.customer().create();
        Product product = TestData.product().stock(stock).create();
        Object body = TestData.order().customerId(customer.id()).item(product.id(), 1).body();

        CountDownLatch ready = new CountDownLatch(buyers);
        CountDownLatch go = new CountDownLatch(1);
        List<Response> responses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(buyers)) {
            List<Future<Response>> futures = new ArrayList<>();
            for (int i = 0; i < buyers; i++) {
                futures.add(pool.submit(() -> {
                    var request = asAdmin().body(body); // build the request before the start signal
                    ready.countDown();
                    go.await();
                    return request.post("/orders");
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            for (Future<Response> future : futures) {
                responses.add(future.get(60, TimeUnit.SECONDS));
            }
        }

        assertThat(responses).extracting(Response::statusCode).filteredOn(s -> s == 201).hasSize(stock);
        assertThat(responses).extracting(Response::statusCode).filteredOn(s -> s == 409).hasSize(buyers - stock);
        assertThat(responses).filteredOn(r -> r.statusCode() == 409)
                .extracting(r -> r.jsonPath().getString("type"))
                .containsOnly(PROBLEM_BASE + "insufficient-stock");

        assertThat(Db.stockOf(product.id())).isZero();
        assertThat(Db.countOrderItemsOfProduct(product.id())).isEqualTo(stock);
        assertThat(Db.countOrdersOfCustomer(customer.id())).isEqualTo(stock);
        assertThat(Db.ordersOfCustomer(customer.id()))
                .extracting(OrderRow::total)
                .allSatisfy(total -> assertThat(total).isEqualByComparingTo(new BigDecimal("10.00")));
    }
}

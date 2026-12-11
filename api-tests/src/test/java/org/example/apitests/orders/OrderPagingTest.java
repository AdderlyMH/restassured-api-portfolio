package org.example.apitests.orders;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.restassured.common.mapper.TypeRef;
import io.restassured.specification.RequestSpecification;
import org.example.apitests.model.Order;
import org.example.apitests.model.PageResponse;
import org.example.apitests.model.Product;
import org.example.apitests.support.ApiTest;
import org.example.apitests.support.SeedData;
import org.example.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.example.apitests.model.OrderStatus.CREATED;
import static org.example.apitests.model.OrderStatus.PAID;
import static org.example.apitests.support.Schemas.PAGE;
import static org.example.apitests.support.Schemas.matches;
import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.asAlice;
import static org.example.apitests.support.Specs.problem;
import static org.example.apitests.support.Specs.success;
import static org.hamcrest.Matchers.equalTo;

/**
 * GET /orders paging, sorting and filtering. Other test classes create alice orders concurrently, so totals
 * are never asserted exactly: only the envelope's internal consistency and the ids this test created.
 */
@ApiTest
@Epic("orders-api")
@Feature("Orders listing")
@DisplayName("Orders API: paging, sorting, status filter")
class OrderPagingTest {

    private static PageResponse<Order> list(RequestSpecification caller, Map<String, ?> query) {
        return caller.queryParams(query)
                .get("/orders")
                .then().spec(success(200))
                .body(matches(PAGE))
                .extract().as(new TypeRef<>() {
                });
    }

    private static void assertConsistent(PageResponse<Order> page, int number, int size) {
        assertThat(page.page()).isEqualTo(number);
        assertThat(page.size()).isEqualTo(size);
        assertThat(page.content()).hasSizeLessThanOrEqualTo(size);
        assertThat(page.totalPages()).isEqualTo((int) Math.ceil((double) page.totalElements() / size));
        assertThat(page.totalElements()).isGreaterThanOrEqualTo(page.content().size());
    }

    @Test
    @Tag("smoke")
    @DisplayName("GET /orders as alice defaults to newest first, page 0 of 20, and includes her new order")
    void aliceListsOwnOrders() {
        Product product = TestData.product().stock(5).create();
        Order created = TestData.order().item(product.id(), 1).createAs(asAlice());

        PageResponse<Order> defaults = list(asAlice(), Map.of());
        assertConsistent(defaults, 0, 20);
        assertThat(defaults.sort()).isEqualTo("createdAt: DESC");
        assertThat(defaults.content()).extracting(Order::createdAt)
                .isSortedAccordingTo(Comparator.reverseOrder());

        // A larger page, so orders other classes create meanwhile cannot push ours off it
        PageResponse<Order> page = list(asAlice(), Map.of("size", 100));
        assertThat(page.sort()).isEqualTo("createdAt: DESC");
        assertThat(page.content()).extracting(Order::id).contains(created.id());
        assertThat(page.content()).extracting(Order::customerId).containsOnly(SeedData.aliceCustomerId());
    }

    @Test
    @Tag("smoke")
    @DisplayName("GET /orders?status=PAID returns only PAID orders, including the one this test paid")
    void statusFilter() {
        Product product = TestData.product().stock(5).create();
        Order paid = TestData.order().item(product.id(), 1).createAs(asAlice());
        Order created = TestData.order().item(product.id(), 1).createAs(asAlice());
        TestData.changeStatus(paid.id(), "PAID");

        PageResponse<Order> paidPage = list(asAlice(), Map.of("status", "PAID", "size", 100, "sort", "id,desc"));
        PageResponse<Order> createdPage = list(asAlice(),
                Map.of("status", "CREATED", "size", 100, "sort", "id,desc"));

        assertConsistent(paidPage, 0, 100);
        assertThat(paidPage.sort()).isEqualTo("id: DESC");
        assertThat(paidPage.content()).extracting(Order::status).containsOnly(PAID);
        assertThat(paidPage.content()).extracting(Order::id).contains(paid.id()).doesNotContain(created.id());

        assertThat(createdPage.content()).extracting(Order::status).containsOnly(CREATED);
        assertThat(createdPage.content()).extracting(Order::id).contains(created.id()).doesNotContain(paid.id());
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /orders?status=PAID as admin includes other customers' orders (Bob's)")
    void adminStatusFilterSeesEveryone() {
        PageResponse<Order> page = list(asAdmin(), Map.of("status", "PAID", "size", 100, "sort", "id,asc"));

        assertThat(page.content()).extracting(Order::status).containsOnly(PAID);
        assertThat(page.content()).extracting(Order::id).contains(SeedData.bobsPaidOrderId());
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /orders as alice never returns other customers' orders")
    void aliceSeesOnlyHerOrders() {
        PageResponse<Order> page = list(asAlice(), Map.of("size", 100, "sort", "id,asc"));

        assertThat(page.content()).extracting(Order::customerId).containsOnly(SeedData.aliceCustomerId());
        assertThat(page.content()).extracting(Order::id).doesNotContain(SeedData.bobsPaidOrderId());
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /orders sorted by total ascending returns non-decreasing totals")
    void sortByTotal() {
        Product cheap = TestData.product().price("1.00").stock(5).create();
        Product pricey = TestData.product().price("900.00").stock(5).create();
        TestData.order().item(cheap.id(), 1).createAs(asAlice());
        TestData.order().item(pricey.id(), 1).createAs(asAlice());

        PageResponse<Order> page = list(asAlice(), Map.of("size", 50, "sort", "total,asc"));

        assertThat(page.sort()).isEqualTo("total: ASC");
        assertThat(page.content()).hasSizeGreaterThanOrEqualTo(2);
        assertThat(page.content()).extracting(Order::total).isSorted();
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /orders pages 0 and 1 (size 2, by id asc) are consecutive and disjoint")
    void consecutivePages() {
        // Sorted by id ascending without a filter: concurrent inserts append at the end and nothing is
        // deleted, so the first pages stay stable while other test classes run
        PageResponse<Order> first = list(asAdmin(), Map.of("size", 2, "sort", "id,asc"));
        PageResponse<Order> second = list(asAdmin(), Map.of("size", 2, "sort", "id,asc", "page", 1));

        assertConsistent(first, 0, 2);
        assertConsistent(second, 1, 2);
        assertThat(first.sort()).isEqualTo("id: ASC");
        assertThat(first.content()).hasSize(2).extracting(Order::id).isSorted();
        // The two seeded orders (alice's and Bob's) have the lowest ids
        assertThat(first.content()).extracting(Order::id).contains(SeedData.bobsPaidOrderId());
        assertThat(second.content()).extracting(Order::id)
                .allSatisfy(id -> assertThat(id).isGreaterThan(first.content().getLast().id()));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /orders?status=LOST returns 400")
    void unknownStatusFilter() {
        // Built by Spring MVC itself (type mismatch): status, title and detail, no type/instance
        asAdmin().queryParam("status", "LOST")
                .get("/orders")
                .then().spec(problem(400))
                .body("detail", equalTo("Failed to convert 'status' with value: 'LOST'"));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /orders with an unknown sort property returns 400 invalid-sort")
    void unknownSort() {
        asAdmin().queryParam("sort", "nope,asc")
                .get("/orders")
                .then().spec(problem(400, "invalid-sort", "Invalid sort property", "/orders"));
    }
}

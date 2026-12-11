package org.example.apitests.support;

import io.restassured.common.mapper.TypeRef;
import org.example.apitests.model.Customer;
import org.example.apitests.model.Order;
import org.example.apitests.model.PageResponse;

import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.asAlice;
import static org.example.apitests.support.Specs.success;

/**
 * Rows from orders-api's V2__seed.sql. Ids are looked up through the API (and cached), never hard-coded.
 * Tests only read seeded data; they never order seeded products or change seeded orders.
 */
public final class SeedData {

    public static final String ALICE_NAME = "Alice Smith";
    public static final String ALICE_EMAIL = "alice@example.com";
    public static final String BOB_NAME = "Bob Jones";
    public static final String BOB_EMAIL = "bob@example.com";
    public static final int SEEDED_PRODUCTS = 5;

    private static volatile Long aliceCustomerId;
    private static volatile Long bobCustomerId;
    private static volatile Long bobsPaidOrderId;

    private SeedData() {
    }

    /** Alice's customer id, from GET /customers/me. */
    public static long aliceCustomerId() {
        if (aliceCustomerId == null) {
            aliceCustomerId = asAlice().get("/customers/me")
                    .then().spec(success(200))
                    .extract().as(Customer.class).id();
        }
        return aliceCustomerId;
    }

    /** Bob Jones: a customer without a login. */
    public static long bobCustomerId() {
        if (bobCustomerId == null) {
            PageResponse<Customer> page = asAdmin()
                    .queryParam("size", 100).queryParam("sort", "id,asc")
                    .get("/customers")
                    .then().spec(success(200))
                    .extract().as(new TypeRef<>() {
                    });
            bobCustomerId = page.content().stream()
                    .filter(c -> BOB_EMAIL.equals(c.email()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Seeded customer " + BOB_EMAIL + " not found"))
                    .id();
        }
        return bobCustomerId;
    }

    /** Bob's seeded PAID order: the target of the ownership tests (alice must get 404, not 403). */
    public static long bobsPaidOrderId() {
        if (bobsPaidOrderId == null) {
            long bob = bobCustomerId();
            PageResponse<Order> page = asAdmin()
                    .queryParam("status", "PAID").queryParam("size", 100).queryParam("sort", "id,asc")
                    .get("/orders")
                    .then().spec(success(200))
                    .extract().as(new TypeRef<>() {
                    });
            bobsPaidOrderId = page.content().stream()
                    .filter(o -> o.customerId() == bob)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Seeded PAID order of " + BOB_NAME + " not found"))
                    .id();
        }
        return bobsPaidOrderId;
    }
}

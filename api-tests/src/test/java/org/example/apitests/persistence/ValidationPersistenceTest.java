package org.example.apitests.persistence;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import org.example.apitests.model.Customer;
import org.example.apitests.model.Product;
import org.example.apitests.support.ApiTest;
import org.example.apitests.support.Db;
import org.example.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.problem;
import static org.example.apitests.support.Specs.validationError;

@ApiTest
@Tag("db")
@Epic("orders-api")
@Feature("Persistence: rejected requests")
@DisplayName("Persistence: 400 responses write no rows")
class ValidationPersistenceTest {

    @Test
    @Tag("regression")
    @DisplayName("POST /orders with quantity 0 returns 400 and writes no order for the customer")
    void invalidOrderWritesNothing() {
        Customer customer = TestData.customer().create();
        Product product = TestData.product().stock(5).create();

        asAdmin().body(TestData.order().customerId(customer.id()).item(product.id(), 0).body())
                .post("/orders")
                .then().spec(validationError("/orders"));

        assertThat(Db.countOrdersOfCustomer(customer.id())).isZero();
        assertThat(Db.stockOf(product.id())).isEqualTo(5);
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /orders with an unreadable body returns 400 and writes no order for the customer")
    void unreadableOrderBodyWritesNothing() {
        Customer customer = TestData.customer().create();
        Product product = TestData.product().stock(5).create();

        // Truncated JSON: rejected by Spring MVC itself (no type/instance in the problem)
        asAdmin().body("{\"customerId\": " + customer.id() + ", \"items\": [{\"productId\": " + product.id())
                .post("/orders")
                .then().spec(problem(400));

        assertThat(Db.countOrdersOfCustomer(customer.id())).isZero();
        assertThat(Db.stockOf(product.id())).isEqualTo(5);
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /products with a negative price returns 400 and writes no product with that SKU")
    void invalidProductWritesNothing() {
        String sku = "BAD-" + TestData.unique();

        asAdmin().body(TestData.product().sku(sku).price("-1.00").body())
                .post("/products")
                .then().spec(validationError("/products"));

        assertThat(Db.countProductsWithSku(sku)).isZero();
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /customers with an invalid email returns 400 and writes no customer with that email")
    void invalidCustomerWritesNothing() {
        String email = "not-an-email-" + TestData.unique().toLowerCase(Locale.ROOT);

        asAdmin().body(TestData.customer().email(email).body())
                .post("/customers")
                .then().spec(validationError("/customers"));

        assertThat(Db.countCustomersWithEmail(email)).isZero();
    }
}

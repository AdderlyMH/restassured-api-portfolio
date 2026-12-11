package org.example.apitests.persistence;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import org.example.apitests.model.Product;
import org.example.apitests.support.ApiTest;
import org.example.apitests.support.Db;
import org.example.apitests.support.Db.ProductRow;
import org.example.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.problem;
import static org.example.apitests.support.Specs.success;

@ApiTest
@Tag("db")
@Epic("orders-api")
@Feature("Persistence: products")
@DisplayName("Persistence: products")
class ProductPersistenceTest {

    @Test
    @Tag("smoke")
    @DisplayName("POST /products stores the price exactly as NUMERIC(12,2) and the stock as sent")
    void productStoredExactly() {
        Product created = TestData.product().price("19.99").stock(7).create();

        ProductRow row = Db.product(created.id());
        assertThat(row.sku()).isEqualTo(created.sku());
        assertThat(row.name()).isEqualTo(created.name());
        assertThat(row.price()).isEqualTo(new BigDecimal("19.99")); // equals: value and scale 2
        assertThat(row.stock()).isEqualTo(7);

        Product reread = asAdmin().get("/products/{id}", created.id())
                .then().spec(success(200)).extract().as(Product.class);
        assertThat(reread.createdAt()).isEqualTo(row.createdAt());
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /products with a duplicate SKU returns 409 and leaves exactly one row")
    void duplicateSkuLeavesOneRow() {
        Product original = TestData.product().create();

        asAdmin().body(TestData.product().sku(original.sku()).body())
                .post("/products")
                .then().spec(problem(409, "duplicate-resource", "Resource already exists", "/products"));

        assertThat(Db.countProductsWithSku(original.sku())).isEqualTo(1);
        assertThat(Db.findProductBySku(original.sku())).get()
                .extracting(ProductRow::id, ProductRow::name)
                .containsExactly(original.id(), original.name());
    }

    @Test
    @Tag("smoke")
    @DisplayName("A product inserted by SQL is returned by GET /products/{id} with the same values")
    void sqlInsertedProductIsReadByApi() {
        String suffix = TestData.unique();
        ProductRow row = Db.insertProduct("SQL-" + suffix, "SQL seeded " + suffix, new BigDecimal("1234.56"), 42);

        Product product = asAdmin().get("/products/{id}", row.id())
                .then().spec(success(200)).extract().as(Product.class);

        assertThat(product.id()).isEqualTo(row.id());
        assertThat(product.sku()).isEqualTo(row.sku());
        assertThat(product.name()).isEqualTo(row.name());
        assertThat(product.price()).isEqualByComparingTo(row.price()).isEqualByComparingTo("1234.56");
        assertThat(product.stock()).isEqualTo(42);
        assertThat(product.createdAt()).isEqualTo(row.createdAt());
    }
}

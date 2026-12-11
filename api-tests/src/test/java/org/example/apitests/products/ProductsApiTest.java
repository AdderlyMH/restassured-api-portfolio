package org.example.apitests.products;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.restassured.common.mapper.TypeRef;
import io.restassured.response.Response;
import org.example.apitests.model.FieldError;
import org.example.apitests.model.PageResponse;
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
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.example.apitests.support.Schemas.PAGE;
import static org.example.apitests.support.Schemas.PRODUCT;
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
@Feature("Products")
@DisplayName("Products API")
class ProductsApiTest {

    @Test
    @Tag("smoke")
    @DisplayName("POST /products as admin creates a product (201, Location, exact price)")
    void adminCreatesProduct() {
        var request = TestData.product().price("1234.50").stock(7);

        Response response = asAdmin().body(request.body()).post("/products");
        Product created = response.then().spec(success(201))
                .body(matches(PRODUCT))
                // JSON numbers are BigDecimal: compares value and scale exactly
                .body("price", equalTo(new BigDecimal("1234.50")))
                .extract().as(Product.class);

        assertThat(response.header("Location")).endsWith("/products/" + created.id());
        assertThat(created.sku()).isEqualTo(request.body().get("sku"));
        assertThat(created.name()).isEqualTo(request.body().get("name"));
        assertThat(created.price()).isEqualTo(new BigDecimal("1234.50"));
        assertThat(created.stock()).isEqualTo(7);
        assertThat(created.createdAt()).isNotNull();
    }

    @Test
    @Tag("smoke")
    @DisplayName("GET /products/{id} returns the product to admin and to alice")
    void getProductById() {
        Product created = TestData.product().price("19.99").stock(3).create();

        Product asAdmin = asAdmin().get("/products/{id}", created.id())
                .then().spec(success(200))
                .body(matches(PRODUCT))
                .extract().as(Product.class);
        Product asAlice = asAlice().get("/products/{id}", created.id())
                .then().spec(success(200))
                .extract().as(Product.class);

        // POST echoes a nanosecond createdAt; PostgreSQL stores (rounded) microseconds
        assertThat(asAdmin).usingRecursiveComparison().ignoringFields("createdAt").isEqualTo(created);
        assertThat(asAdmin.createdAt()).isCloseTo(created.createdAt(), within(1, ChronoUnit.MICROS));
        assertThat(asAlice).isEqualTo(asAdmin);
    }

    @Test
    @Tag("smoke")
    @DisplayName("GET /products sorted by price descending returns a page in that order")
    void listProductsSortedByPrice() {
        PageResponse<Product> page = asAlice()
                .queryParam("page", 0).queryParam("size", 10).queryParam("sort", "price,desc")
                .get("/products")
                .then().spec(success(200))
                .body(matches(PAGE))
                .extract().as(new TypeRef<>() {
                });

        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(10);
        assertThat(page.sort()).isEqualTo("price: DESC");
        assertThat(page.content()).isNotEmpty().hasSizeLessThanOrEqualTo(10);
        assertThat(page.content()).extracting(Product::price).isSortedAccordingTo(Comparator.reverseOrder());
        assertThat(page.totalElements()).isGreaterThanOrEqualTo(SeedData.SEEDED_PRODUCTS);
        assertThat(page.totalPages()).isEqualTo((int) Math.ceil(page.totalElements() / 10.0));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /products pages do not overlap")
    void pagesDoNotOverlap() {
        PageResponse<Product> first = productsPage(0);
        PageResponse<Product> second = productsPage(1);

        assertThat(first.content()).hasSize(2);
        assertThat(second.page()).isEqualTo(1);
        assertThat(second.content()).extracting(Product::id)
                .allSatisfy(id -> assertThat(id).isGreaterThan(first.content().get(1).id()));
    }

    private static PageResponse<Product> productsPage(int page) {
        return asAdmin().queryParam("page", page).queryParam("size", 2).queryParam("sort", "id,asc")
                .get("/products")
                .then().spec(success(200))
                .extract().as(new TypeRef<>() {
                });
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /products caps the page size at 100")
    void pageSizeIsCapped() {
        asAdmin().queryParam("size", 500)
                .get("/products")
                .then().spec(success(200))
                .body("size", equalTo(100));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /products with an unknown sort property returns 400 invalid-sort")
    void unknownSortProperty() {
        asAdmin().queryParam("sort", "nope,asc")
                .get("/products")
                .then().spec(problem(400, "invalid-sort", "Invalid sort property", "/products"))
                .body(matches(PROBLEM))
                .body("detail", equalTo("Unknown property 'nope'"));
    }

    static Stream<Arguments> invalidProducts() {
        return Stream.of(
                arguments("negative price", TestData.product().price("-1.00"), "price",
                        "must be greater than or equal to 0.01"),
                arguments("zero price", TestData.product().price("0.00"), "price",
                        "must be greater than or equal to 0.01"),
                arguments("three decimals", TestData.product().price("9.999"), "price",
                        "numeric value out of bounds (<10 digits>.<2 digits> expected)"),
                arguments("missing price", TestData.product().price(null), "price", "must not be null"),
                arguments("negative stock", TestData.product().stock(-1), "stock",
                        "must be greater than or equal to 0"),
                arguments("lower-case sku", TestData.product().sku("bad-sku"), "sku",
                        "must contain only uppercase letters, digits or '-'"),
                arguments("blank name", TestData.product().name(""), "name", "must not be blank"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidProducts")
    @Tag("regression")
    @DisplayName("POST /products with an invalid field returns 400 validation-error")
    void invalidProductIsRejected(String description, TestData.ProductBuilder product, String field,
                                  String message) {
        Problem problem = asAdmin().body(product.body())
                .post("/products")
                .then().spec(validationError("/products"))
                .body(matches(PROBLEM))
                .extract().as(Problem.class);

        assertThat(problem.errors()).containsExactly(new FieldError(field, message));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /products with an existing SKU returns 409 duplicate-resource")
    void duplicateSku() {
        Product existing = TestData.product().create();

        asAdmin().body(TestData.product().sku(existing.sku()).body())
                .post("/products")
                .then().spec(problem(409, "duplicate-resource", "Resource already exists", "/products"))
                .body("detail", equalTo("A product with SKU %s already exists".formatted(existing.sku())));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /products as alice returns 403")
    void aliceCannotCreateProduct() {
        asAlice().body(TestData.product().body())
                .post("/products")
                .then().spec(forbidden("/products"))
                .body(matches(PROBLEM));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /products/{id} with an unknown id returns 404")
    void unknownProduct() {
        asAlice().get("/products/{id}", Long.MAX_VALUE)
                .then().spec(notFound("/products/" + Long.MAX_VALUE))
                .body("detail", equalTo("Product " + Long.MAX_VALUE + " not found"));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /products without credentials returns 401")
    void listWithoutCredentials() {
        anonymous().get("/products")
                .then().spec(unauthorized("/products"));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /products/{id} with a wrong password returns 401")
    void getWithWrongPassword() {
        as("alice", "not-alice123").get("/products/{id}", 1)
                .then().spec(unauthorized("/products/1"));
    }
}

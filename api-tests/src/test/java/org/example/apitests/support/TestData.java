package org.example.apitests.support;

import io.restassured.specification.RequestSpecification;
import org.example.apitests.model.Customer;
import org.example.apitests.model.Order;
import org.example.apitests.model.Product;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.success;

/**
 * Builders for request bodies and for test data created through the API as admin.
 * <p>
 * Every customer and product gets a unique email/SKU/name, so tests never collide when run in parallel or
 * repeatedly against the same database. Tests that depend on stock create their own product with a known
 * stock; seeded products are never ordered from.
 */
public final class TestData {

    private TestData() {
    }

    /** 12 random hex characters, upper case. */
    public static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    }

    public static CustomerBuilder customer() {
        return new CustomerBuilder();
    }

    public static ProductBuilder product() {
        return new ProductBuilder();
    }

    public static OrderBuilder order() {
        return new OrderBuilder();
    }

    /** Current stock of a product, read through the API. */
    public static int stockOf(long productId) {
        return asAdmin().get("/products/{id}", productId)
                .then().spec(success(200))
                .extract().as(Product.class).stock();
    }

    /** Admin status change that must succeed. */
    public static Order changeStatus(long orderId, String status) {
        return asAdmin().body(Map.of("status", status))
                .patch("/orders/{id}/status", orderId)
                .then().spec(success(200))
                .extract().as(Order.class);
    }

    /** A JSON object body that leaves out null members, so "missing field" cases are really missing. */
    private static Map<String, Object> body(Object... keyValues) {
        Map<String, Object> body = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            if (keyValues[i + 1] != null) {
                body.put((String) keyValues[i], keyValues[i + 1]);
            }
        }
        return body;
    }

    public static final class CustomerBuilder {
        private final String suffix = unique().toLowerCase(Locale.ROOT);
        private String name = "Customer " + suffix;
        private String email = "customer." + suffix + "@example.test";
        private String username;

        public CustomerBuilder name(String name) {
            this.name = name;
            return this;
        }

        public CustomerBuilder email(String email) {
            this.email = email;
            return this;
        }

        public CustomerBuilder username(String username) {
            this.username = username;
            return this;
        }

        /** A valid, unique login name for this customer. */
        public CustomerBuilder withUsername() {
            return username("user-" + suffix);
        }

        public Map<String, Object> body() {
            return TestData.body("name", name, "email", email, "username", username);
        }

        public Customer create() {
            return asAdmin().body(body())
                    .post("/customers")
                    .then().spec(success(201))
                    .extract().as(Customer.class);
        }
    }

    public static final class ProductBuilder {
        private final String suffix = unique();
        private String sku = "SKU-" + suffix;
        private String name = "Product " + suffix;
        private Object price = new BigDecimal("10.00");
        private Object stock = 10;

        public ProductBuilder sku(String sku) {
            this.sku = sku;
            return this;
        }

        public ProductBuilder name(String name) {
            this.name = name;
            return this;
        }

        /** Takes Object so invalid values (null, negative, too many decimals) can be sent as well. */
        public ProductBuilder price(Object price) {
            this.price = price instanceof String s ? new BigDecimal(s) : price;
            return this;
        }

        public ProductBuilder stock(Object stock) {
            this.stock = stock;
            return this;
        }

        public Map<String, Object> body() {
            return TestData.body("sku", sku, "name", name, "price", price, "stock", stock);
        }

        public Product create() {
            return asAdmin().body(body())
                    .post("/products")
                    .then().spec(success(201))
                    .extract().as(Product.class);
        }
    }

    public static final class OrderBuilder {
        private Long customerId;
        private List<Map<String, Object>> items = new ArrayList<>();

        /** Required when an admin creates the order; customers may leave it out. */
        public OrderBuilder customerId(Long customerId) {
            this.customerId = customerId;
            return this;
        }

        public OrderBuilder item(Long productId, Integer quantity) {
            items.add(TestData.body("productId", productId, "quantity", quantity));
            return this;
        }

        /** Leave the items member out of the body entirely. */
        public OrderBuilder noItems() {
            items = null;
            return this;
        }

        public Map<String, Object> body() {
            return TestData.body("customerId", customerId, "items", items);
        }

        /** Creates the order with the given caller, e.g. {@code Specs.asAlice()}. */
        public Order createAs(RequestSpecification caller) {
            return caller.body(body())
                    .post("/orders")
                    .then().spec(success(201))
                    .extract().as(Order.class);
        }
    }
}

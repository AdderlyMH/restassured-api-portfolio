package org.example.apitests.support;

import io.qameta.allure.Allure;
import org.example.apitests.model.OrderStatus;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * Direct, read-mostly access to orders-api's PostgreSQL database for verification, seeding and cleanup. The API
 * itself is still exercised only over HTTP.
 * <p>
 * Plain {@code java.sql}: every call opens its own short-lived connection, so the class holds no state and is
 * safe to use from test classes running in parallel. Connection settings come from {@link TestConfig}
 * (the Testcontainers database, or {@code DB_URL} / {@code DB_USERNAME} / {@code DB_PASSWORD} with
 * {@code BASE_URL}). Inside a test each query is an Allure step with its result attached.
 * <p>
 * Tables: {@code customer}, {@code product}, {@code orders}, {@code order_item}. NUMERIC maps to
 * {@link BigDecimal}, TIMESTAMPTZ to {@link Instant} (via {@link OffsetDateTime}; microsecond precision).
 */
public final class Db {

    public record CustomerRow(long id, String name, String email, String username, Instant createdAt) {
    }

    public record ProductRow(long id, String sku, String name, BigDecimal price, int stock, Instant createdAt) {
    }

    public record OrderRow(long id, long customerId, OrderStatus status, BigDecimal total, long version,
                           Instant createdAt, Instant updatedAt) {
    }

    public record OrderItemRow(long id, long orderId, long productId, int quantity, BigDecimal unitPrice) {
    }

    @FunctionalInterface
    interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    private static final String CUSTOMER_COLUMNS = "id, name, email, username, created_at";
    private static final String PRODUCT_COLUMNS = "id, sku, name, price, stock, created_at";
    private static final String ORDER_COLUMNS = "id, customer_id, status, total, version, created_at, updated_at";
    private static final String ORDER_ITEM_COLUMNS = "id, order_id, product_id, quantity, unit_price";

    private static final RowMapper<CustomerRow> CUSTOMER = rs -> new CustomerRow(rs.getLong("id"),
            rs.getString("name"), rs.getString("email"), rs.getString("username"), instant(rs, "created_at"));
    private static final RowMapper<ProductRow> PRODUCT = rs -> new ProductRow(rs.getLong("id"), rs.getString("sku"),
            rs.getString("name"), rs.getBigDecimal("price"), rs.getInt("stock"), instant(rs, "created_at"));
    private static final RowMapper<OrderRow> ORDER = rs -> new OrderRow(rs.getLong("id"), rs.getLong("customer_id"),
            OrderStatus.valueOf(rs.getString("status")), rs.getBigDecimal("total"), rs.getLong("version"),
            instant(rs, "created_at"), instant(rs, "updated_at"));
    private static final RowMapper<OrderItemRow> ORDER_ITEM = rs -> new OrderItemRow(rs.getLong("id"),
            rs.getLong("order_id"), rs.getLong("product_id"), rs.getInt("quantity"), rs.getBigDecimal("unit_price"));

    private Db() {
    }

    // ---- customer -------------------------------------------------------------------------------------------

    public static CustomerRow customer(long id) {
        return single("SELECT " + CUSTOMER_COLUMNS + " FROM customer WHERE id = ?", CUSTOMER, id)
                .orElseThrow(() -> missing("customer", id));
    }

    public static Optional<CustomerRow> findCustomerByEmail(String email) {
        return single("SELECT " + CUSTOMER_COLUMNS + " FROM customer WHERE email = ?", CUSTOMER, email);
    }

    public static long customerIdByUsername(String username) {
        return single("SELECT id FROM customer WHERE username = ?", rs -> rs.getLong(1), username)
                .orElseThrow(() -> new AssertionError("No customer row with username " + username));
    }

    public static long countCustomersWithEmail(String email) {
        return count("SELECT count(*) FROM customer WHERE email = ?", email);
    }

    // ---- product --------------------------------------------------------------------------------------------

    public static ProductRow product(long id) {
        return single("SELECT " + PRODUCT_COLUMNS + " FROM product WHERE id = ?", PRODUCT, id)
                .orElseThrow(() -> missing("product", id));
    }

    public static Optional<ProductRow> findProductBySku(String sku) {
        return single("SELECT " + PRODUCT_COLUMNS + " FROM product WHERE sku = ?", PRODUCT, sku);
    }

    public static int stockOf(long productId) {
        return single("SELECT stock FROM product WHERE id = ?", rs -> rs.getInt(1), productId)
                .orElseThrow(() -> missing("product", productId));
    }

    public static long countProductsWithSku(String sku) {
        return count("SELECT count(*) FROM product WHERE sku = ?", sku);
    }

    /**
     * Seeds a product directly in the database (for DB-to-API checks). It gets a regular identity id above the
     * run's watermark, so the end-of-run cleanup removes it like any API-created row.
     */
    public static ProductRow insertProduct(String sku, String name, BigDecimal price, int stock) {
        return single("INSERT INTO product (sku, name, price, stock) VALUES (?, ?, ?, ?) RETURNING " + PRODUCT_COLUMNS,
                PRODUCT, sku, name, price, stock)
                .orElseThrow();
    }

    // ---- orders / order_item --------------------------------------------------------------------------------

    public static OrderRow order(long id) {
        return single("SELECT " + ORDER_COLUMNS + " FROM orders WHERE id = ?", ORDER, id)
                .orElseThrow(() -> missing("orders", id));
    }

    public static List<OrderRow> ordersOfCustomer(long customerId) {
        return query("SELECT " + ORDER_COLUMNS + " FROM orders WHERE customer_id = ? ORDER BY id", ORDER, customerId);
    }

    public static long countOrdersOfCustomer(long customerId) {
        return count("SELECT count(*) FROM orders WHERE customer_id = ?", customerId);
    }

    public static List<OrderItemRow> orderItems(long orderId) {
        return query("SELECT " + ORDER_ITEM_COLUMNS + " FROM order_item WHERE order_id = ? ORDER BY product_id",
                ORDER_ITEM, orderId);
    }

    public static long countOrderItemsOfProduct(long productId) {
        return count("SELECT count(*) FROM order_item WHERE product_id = ?", productId);
    }

    /** {@code sum(quantity * unit_price)} of an order's lines, computed by PostgreSQL. */
    public static BigDecimal sumOfLines(long orderId) {
        return single("SELECT coalesce(sum(quantity * unit_price), 0) FROM order_item WHERE order_id = ?",
                rs -> rs.getBigDecimal(1), orderId)
                .orElseThrow();
    }

    // ---- plumbing -------------------------------------------------------------------------------------------

    static long count(String sql, Object... params) {
        return single(sql, rs -> rs.getLong(1), params).orElseThrow();
    }

    static <T> Optional<T> single(String sql, RowMapper<T> mapper, Object... params) {
        List<T> rows = query(sql, mapper, params);
        if (rows.size() > 1) {
            throw new AssertionError("Expected at most one row, got %d: %s".formatted(rows.size(), sql));
        }
        return rows.stream().findFirst();
    }

    /** Runs a query (or an INSERT/UPDATE ... RETURNING), as an Allure step when a test is running. */
    static <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
        if (!inAllureTest()) {
            return execute(sql, mapper, params);
        }
        String title = "SQL: " + sql + (params.length == 0 ? "" : "  " + Arrays.toString(params));
        return Allure.step(title, () -> {
            List<T> rows = execute(sql, mapper, params);
            Allure.addAttachment("Result (" + rows.size() + " row" + (rows.size() == 1 ? "" : "s") + ")",
                    "text/plain", rows.isEmpty() ? "(no rows)"
                            : rows.stream().map(String::valueOf).collect(Collectors.joining("\n")));
            return rows;
        });
    }

    private static <T> List<T> execute(String sql, RowMapper<T> mapper, Object... params) {
        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                statement.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = statement.executeQuery()) {
                List<T> rows = new ArrayList<>();
                while (rs.next()) {
                    rows.add(mapper.map(rs));
                }
                return rows;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("SQL failed: %s %s: %s".formatted(sql, Arrays.toString(params),
                    e.getMessage()), e);
        }
    }

    /**
     * A new connection to the database under test. Fails fast (5 s connect timeout) with a message that names
     * the JDBC URL and how to override it.
     */
    static Connection connect() {
        if (!TestConfig.dbChecksEnabled()) {
            throw new IllegalStateException("DB_CHECKS=false, but a test tried to open a database connection. "
                    + "Exclude the database-backed tests with -DexcludedGroups=db.");
        }
        String url = TestConfig.jdbcUrl();
        Properties props = new Properties();
        props.setProperty("user", TestConfig.dbUsername());
        props.setProperty("password", TestConfig.dbPassword());
        props.setProperty("connectTimeout", "5");
        props.setProperty("socketTimeout", "60");
        props.setProperty("ApplicationName", "api-tests");
        try {
            return DriverManager.getConnection(url, props);
        } catch (SQLException e) {
            throw new IllegalStateException(("Cannot connect to the orders database at %s as %s (%s). Override it "
                    + "with DB_URL, DB_USERNAME and DB_PASSWORD (system properties or environment variables), or "
                    + "run without database checks: -DDB_CHECKS=false -DexcludedGroups=db")
                    .formatted(url, TestConfig.dbUsername(), e.getMessage()), e);
        }
    }

    private static boolean inAllureTest() {
        return Allure.getLifecycle().getCurrentTestCaseOrStep().isPresent();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static AssertionError missing(String table, long id) {
        return new AssertionError("No %s row with id %d".formatted(table, id));
    }
}

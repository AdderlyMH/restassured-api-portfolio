package org.example.apitests.support;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Leaves the database as the run found it: unique test data plus a watermark cleanup, never TRUNCATE.
 * <ol>
 *     <li>{@link #baseline()} (once, when the environment starts) records max(id) and count(*) of every table and
 *     a snapshot of the V2 seed rows: price and stock of the seeded products, status/total/version of the
 *     seeded orders.</li>
 *     <li>{@link #cleanUpAndVerify()} (once, after the last test) deletes every row above the watermark in FK
 *     order (orders, whose order_item rows cascade, then product, then customer) and compares counts and the
 *     snapshot with the baseline.</li>
 * </ol>
 * Identity ids only grow, so the rows above the watermark are exactly the rows this run created, provided that
 * nothing else writes to the database during the run (an assumption in {@code BASE_URL} mode).
 */
final class DbGuard {

    private static final List<String> TABLES = List.of("customer", "product", "orders", "order_item");
    /** Products from V2__seed.sql. */
    private static final List<String> SEEDED_SKUS = List.of("KB-001", "MS-001", "MN-027", "HD-001", "CB-USB");
    /** Customers from V2__seed.sql whose orders are seeded. */
    private static final List<String> SEEDED_EMAILS = List.of(SeedData.ALICE_EMAIL, SeedData.BOB_EMAIL);

    record TableState(long maxId, long count) {
    }

    record ProductState(BigDecimal price, int stock) {
    }

    record OrderState(String status, BigDecimal total, long version) {
    }

    private final Map<String, TableState> tables;
    private final Map<String, ProductState> seededProducts;
    private final Map<Long, OrderState> seededOrders;

    private DbGuard(Map<String, TableState> tables, Map<String, ProductState> seededProducts,
                    Map<Long, OrderState> seededOrders) {
        this.tables = tables;
        this.seededProducts = seededProducts;
        this.seededOrders = seededOrders;
    }

    static DbGuard baseline() {
        DbGuard guard = new DbGuard(tableStates(), seededProducts(), seededOrders(List.of()));
        System.out.printf("[api-tests] DB baseline at %s: %s; seeded products %s; %d orders of %s%n",
                TestConfig.jdbcUrl(), guard.tables, guard.seededProducts.keySet(), guard.seededOrders.size(),
                SEEDED_EMAILS);
        return guard;
    }

    /** Deletes the run's rows and returns every difference from the baseline (empty if none). */
    List<String> cleanUpAndVerify() {
        List<String> differences = new ArrayList<>();
        try {
            cleanUp();
        } catch (RuntimeException e) {
            differences.add("cleanup failed: " + e.getMessage());
        }

        Map<String, TableState> now = tableStates();
        for (String table : TABLES) {
            long before = tables.get(table).count();
            long after = now.get(table).count();
            if (before != after) {
                differences.add("%s: count %d != baseline %d (max(id) now %d, watermark %d)".formatted(table, after,
                        before, now.get(table).maxId(), tables.get(table).maxId()));
            }
        }
        compare("seeded product", seededProducts, seededProducts(), differences);
        compare("seeded order", seededOrders, seededOrders(List.copyOf(seededOrders.keySet())), differences);
        return differences;
    }

    private void cleanUp() {
        // FK order: orders (order_item cascades), then any stray order_item, then product, then customer
        String[][] deletes = {
                {"orders", "DELETE FROM orders WHERE id > ?"},
                {"order_item", "DELETE FROM order_item WHERE id > ?"},
                {"product", "DELETE FROM product WHERE id > ?"},
                {"customer", "DELETE FROM customer WHERE id > ?"},
        };
        Map<String, Integer> deleted = new LinkedHashMap<>();
        try (Connection connection = Db.connect()) {
            connection.setAutoCommit(false);
            try {
                for (String[] delete : deletes) {
                    try (PreparedStatement statement = connection.prepareStatement(delete[1])) {
                        statement.setLong(1, tables.get(delete[0]).maxId());
                        deleted.put(delete[0], statement.executeUpdate());
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        System.out.printf("[api-tests] DB cleanup above watermark %s deleted %s%n", watermarks(), deleted);
    }

    private Map<String, Long> watermarks() {
        Map<String, Long> marks = new LinkedHashMap<>();
        tables.forEach((table, state) -> marks.put(table, state.maxId()));
        return marks;
    }

    private static <K, V> void compare(String label, Map<K, V> before, Map<K, V> after, List<String> differences) {
        before.forEach((key, value) -> {
            V current = after.get(key);
            if (!Objects.equals(value, current)) {
                differences.add("%s %s: %s != baseline %s".formatted(label, key,
                        current == null ? "missing" : current, value));
            }
        });
    }

    private static Map<String, TableState> tableStates() {
        Map<String, TableState> states = new LinkedHashMap<>();
        for (String table : TABLES) {
            // Table names come from the constant list above, never from input
            states.put(table, Db.single("SELECT coalesce(max(id), 0), count(*) FROM " + table,
                    rs -> new TableState(rs.getLong(1), rs.getLong(2))).orElseThrow());
        }
        return states;
    }

    private static Map<String, ProductState> seededProducts() {
        Map<String, ProductState> products = new LinkedHashMap<>();
        Db.query("SELECT sku, price, stock FROM product WHERE sku = ANY (?) ORDER BY sku",
                        rs -> Map.entry(rs.getString(1), new ProductState(rs.getBigDecimal(2), rs.getInt(3))),
                        (Object) SEEDED_SKUS.toArray(String[]::new))
                .forEach(e -> products.put(e.getKey(), e.getValue()));
        return products;
    }

    /** The seeded customers' orders (all of them at baseline; afterwards the given ids). */
    private static Map<Long, OrderState> seededOrders(List<Long> ids) {
        Map<Long, OrderState> orders = new LinkedHashMap<>();
        String sql = ids.isEmpty()
                ? "SELECT o.id, o.status, o.total, o.version FROM orders o JOIN customer c ON c.id = o.customer_id "
                  + "WHERE c.email = ANY (?) ORDER BY o.id"
                : "SELECT o.id, o.status, o.total, o.version FROM orders o WHERE o.id = ANY (?) ORDER BY o.id";
        Object param = ids.isEmpty() ? SEEDED_EMAILS.toArray(String[]::new) : ids.toArray(Long[]::new);
        Db.query(sql, rs -> Map.entry(rs.getLong(1), new OrderState(rs.getString(2), rs.getBigDecimal(3),
                        rs.getLong(4))), param)
                .forEach(e -> orders.put(e.getKey(), e.getValue()));
        return orders;
    }
}

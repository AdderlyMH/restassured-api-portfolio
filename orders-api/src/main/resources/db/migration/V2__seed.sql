-- Customers: alice is linked to the "alice" login; bob has no login (useful for ownership checks).
INSERT INTO customer (name, email, username)
VALUES ('Alice Smith', 'alice@example.com', 'alice'),
       ('Bob Jones', 'bob@example.com', NULL);

INSERT INTO product (sku, name, price, stock)
VALUES ('KB-001', 'Mechanical Keyboard', 89.90, 50),
       ('MS-001', 'Wireless Mouse', 24.99, 100),
       ('MN-027', '27-inch Monitor', 279.00, 20),
       ('HD-001', 'Noise-Cancelling Headphones', 199.50, 15),
       ('CB-USB', 'USB-C Cable', 9.99, 3);

-- One order per customer so list/filter/ownership behaviour can be explored right away.
INSERT INTO orders (customer_id, status, total)
VALUES ((SELECT id FROM customer WHERE email = 'alice@example.com'), 'CREATED', 139.88),
       ((SELECT id FROM customer WHERE email = 'bob@example.com'), 'PAID', 279.00);

INSERT INTO order_item (order_id, product_id, quantity, unit_price)
VALUES ((SELECT o.id FROM orders o JOIN customer c ON c.id = o.customer_id WHERE c.email = 'alice@example.com'),
        (SELECT id FROM product WHERE sku = 'KB-001'), 1, 89.90),
       ((SELECT o.id FROM orders o JOIN customer c ON c.id = o.customer_id WHERE c.email = 'alice@example.com'),
        (SELECT id FROM product WHERE sku = 'MS-001'), 2, 24.99),
       ((SELECT o.id FROM orders o JOIN customer c ON c.id = o.customer_id WHERE c.email = 'bob@example.com'),
        (SELECT id FROM product WHERE sku = 'MN-027'), 1, 279.00);

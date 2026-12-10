package org.example.orders.repository;

import org.example.orders.domain.Customer;
import org.example.orders.domain.Order;
import org.example.orders.domain.OrderStatus;
import org.example.orders.domain.Product;
import org.example.testsupport.PostgresTestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs against a real PostgreSQL 18 container with the Flyway migrations (schema + seed) applied,
 * so it also proves the JPA mappings match V1__schema.sql ({@code ddl-auto=validate}).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestcontainersConfiguration.class)
class OrderRepositoryTest {

    @Autowired
    OrderRepository orderRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    TestEntityManager em;

    @Test
    void seedDataIsLoaded() {
        assertThat(customerRepository.findByUsername("alice")).isPresent();
        assertThat(productRepository.count()).isEqualTo(5);
        assertThat(orderRepository.count()).isEqualTo(2);
    }

    @Test
    void persistsOrderWithItemsAndReadsItBackWithEntityGraph() {
        Customer alice = customerRepository.findByUsername("alice").orElseThrow();
        List<Product> products = productRepository.findAll(Sort.by("sku"));
        Product cable = products.stream().filter(p -> p.getSku().equals("CB-USB")).findFirst().orElseThrow();
        Product mouse = products.stream().filter(p -> p.getSku().equals("MS-001")).findFirst().orElseThrow();

        Order order = new Order(alice);
        order.addItem(cable, 3);
        order.addItem(mouse, 1);
        Long id = orderRepository.saveAndFlush(order).getId();
        em.clear();

        Order loaded = orderRepository.findWithItemsById(id).orElseThrow();
        assertThat(loaded.getStatus()).isEqualTo(OrderStatus.CREATED);
        assertThat(loaded.getTotal()).isEqualByComparingTo("54.96"); // 3 x 9.99 + 24.99
        assertThat(loaded.getItems()).extracting(i -> i.getProduct().getSku()).containsExactly("CB-USB", "MS-001");
        assertThat(loaded.getCreatedAt()).isNotNull();
    }

    @Test
    void filtersByCustomerAndStatusWithPaging() {
        Customer alice = customerRepository.findByUsername("alice").orElseThrow();
        PageRequest firstPage = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<Order> aliceCreated = orderRepository.findByCustomerIdAndStatus(alice.getId(), OrderStatus.CREATED, firstPage);
        Page<Order> alicePaid = orderRepository.findByCustomerIdAndStatus(alice.getId(), OrderStatus.PAID, firstPage);
        Page<Order> allPaid = orderRepository.findByStatus(OrderStatus.PAID, firstPage);

        assertThat(aliceCreated.getTotalElements()).isEqualTo(1);
        assertThat(aliceCreated.getContent().getFirst().getCustomer().getUsername()).isEqualTo("alice");
        assertThat(alicePaid.getTotalElements()).isZero();
        assertThat(allPaid.getContent()).extracting(o -> o.getCustomer().getEmail()).containsExactly("bob@example.com");
    }

    @Test
    void lockingQueryReturnsProductsOrderedById() {
        List<Long> ids = productRepository.findAll().stream().map(Product::getId).sorted().toList();

        List<Product> locked = productRepository.findAllByIdForUpdate(List.of(ids.get(2), ids.get(0)));

        assertThat(locked).extracting(Product::getId).containsExactly(ids.get(0), ids.get(2));
    }

    @Test
    void increaseStockIsAppliedAtomicallyInTheDatabase() {
        Product cable = productRepository.findAll().stream()
                .filter(p -> p.getSku().equals("CB-USB")).findFirst().orElseThrow();

        int updated = productRepository.increaseStock(cable.getId(), 4);
        em.clear();

        assertThat(updated).isEqualTo(1);
        assertThat(productRepository.findById(cable.getId()).orElseThrow().getStock()).isEqualTo(7);
    }
}

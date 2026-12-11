package org.example.orders.contract;

import au.com.dius.pact.provider.junit5.HttpTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.State;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import au.com.dius.pact.provider.spring.spring7.PactVerificationSpring7Provider;
import org.apache.hc.core5.http.HttpRequest;
import org.example.orders.domain.OrderStatus;
import org.example.orders.repository.OrderRepository;
import org.example.orders.service.CustomerService;
import org.example.orders.service.OrderService;
import org.example.orders.service.ProductService;
import org.example.orders.service.Requester;
import org.example.orders.web.dto.CustomerDtos.CreateCustomerRequest;
import org.example.orders.web.dto.OrderDtos.CreateOrderRequest;
import org.example.orders.web.dto.OrderDtos.OrderItemRequest;
import org.example.orders.web.dto.ProductDtos.CreateProductRequest;
import org.example.testsupport.PostgresTestcontainersConfiguration;
import org.example.testsupport.TestUsers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;

import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Verifies the pacts of orders-api's consumers (today: shipping-service, from shipping-consumer) against the real
 * application: Spring Boot on a random port with the full security filter chain and GlobalExceptionHandler, on a
 * PostgreSQL 18 container with the Flyway schema and seed. Docker must be running.
 *
 * <p>Pacts are read from the folder in the system property {@code pact.folder} (Surefire sets it to
 * {@code shipping-consumer/target/pacts}; override with {@code -Dpact.folder=...}). Only runs in the Maven profile
 * {@code contract-tests} (tag {@code pact}).
 */
@Tag("pact")
@Provider("orders-api")
@PactFolder("${pact.folder}")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestcontainersConfiguration.class)
class OrdersApiPactVerificationTest {

    static final String PACT_FOLDER_PROPERTY = "pact.folder";
    private static final long MISSING_ORDER_ID = 999999L;
    private static final String ADMIN_AUTHORIZATION = "Basic " + Base64.getEncoder().encodeToString(
            (TestUsers.ADMIN_USERNAME + ":" + TestUsers.ADMIN_PASSWORD).getBytes(StandardCharsets.UTF_8));
    private static final Requester ADMIN = Requester.admin(TestUsers.ADMIN_USERNAME);

    @LocalServerPort
    int port;

    @Autowired
    CustomerService customerService;
    @Autowired
    ProductService productService;
    @Autowired
    OrderService orderService;
    @Autowired
    OrderRepository orderRepository;

    /**
     * Fails before Spring or Docker start if there is nothing to verify, instead of passing silently
     * (Pact itself would also throw NoPactsFoundException, with a less helpful message).
     */
    @BeforeAll
    static void pactsToVerifyExist() {
        String folder = System.getProperty(PACT_FOLDER_PROPERTY);
        if (folder == null || folder.isBlank()) {
            throw new IllegalStateException("System property '" + PACT_FOLDER_PROPERTY + "' is not set; "
                    + "run through Maven: mvnw -Pcontract-tests -pl shipping-consumer,orders-api -am verify");
        }
        File dir = new File(folder).getAbsoluteFile();
        File[] pacts = dir.listFiles((d, name) -> name.endsWith(".json"));
        if (pacts == null || pacts.length == 0) {
            throw new IllegalStateException("Pact folder " + dir + " is missing or has no *.json pact files. "
                    + "Generate it with the shipping-consumer tests in the same build: "
                    + "mvnw -Pcontract-tests -pl shipping-consumer,orders-api -am verify "
                    + "(or point -D" + PACT_FOLDER_PROPERTY + "=... at a folder with pacts)");
        }
    }

    @BeforeEach
    void target(PactVerificationContext context) {
        context.setTarget(new HttpTestTarget("localhost", port));
    }

    /**
     * One invocation per interaction. The pact's Authorization header is only a placeholder
     * (shipping:placeholder, matched by regex); swap it for the real admin credentials before replaying.
     */
    @TestTemplate
    @ExtendWith(PactVerificationSpring7Provider.class)
    void verifyInteraction(PactVerificationContext context, HttpRequest request) {
        request.setHeader(HttpHeaders.AUTHORIZATION, ADMIN_AUTHORIZATION);
        context.verifyInteraction();
    }

    // ---- provider states: real tables through the services; seeded rows are never modified ----

    @State("paid orders exist")
    void paidOrdersExist() {
        long paid = orderRepository.findByStatus(OrderStatus.PAID, PageRequest.of(0, 1)).getTotalElements();
        if (paid == 0) {
            throw new IllegalStateException("Provider state 'paid orders exist': no PAID order in the database; "
                    + "V2__seed.sql is expected to seed Bob Jones's PAID order");
        }
    }

    @State("a PAID order exists")
    Map<String, Object> aPaidOrderExists() {
        long id = createOrder();
        orderService.changeStatus(id, OrderStatus.PAID, ADMIN);
        return Map.of("orderId", id);
    }

    @State("a CREATED order exists")
    Map<String, Object> aCreatedOrderExists() {
        return Map.of("orderId", createOrder());
    }

    @State("no order with id 999999 exists")
    void noOrder999999() {
        if (orderRepository.existsById(MISSING_ORDER_ID)) {
            throw new IllegalStateException(
                    "Provider state 'no order with id 999999 exists': order " + MISSING_ORDER_ID + " exists");
        }
    }

    /** A fresh CREATED order with its own customer and product, so no interaction shares or touches rows. */
    private long createOrder() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        long customerId = customerService.create(new CreateCustomerRequest(
                "Pact Customer " + suffix, "pact-" + suffix + "@example.org", null)).id();
        long productId = productService.create(new CreateProductRequest(
                "PACT-" + suffix.toUpperCase(Locale.ROOT), "Pact product " + suffix,
                new BigDecimal("49.90"), 10)).id();
        return orderService.create(new CreateOrderRequest(customerId,
                List.of(new OrderItemRequest(productId, 1))), ADMIN).id();
    }
}

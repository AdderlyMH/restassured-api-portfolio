package org.example.orders.service;

import org.example.orders.domain.Customer;
import org.example.orders.domain.Order;
import org.example.orders.domain.OrderStatus;
import org.example.orders.domain.Product;
import org.example.orders.error.InsufficientStockException;
import org.example.orders.error.InvalidRequestException;
import org.example.orders.error.InvalidStatusTransitionException;
import org.example.orders.error.NotFoundException;
import org.example.orders.repository.CustomerRepository;
import org.example.orders.repository.OrderRepository;
import org.example.orders.repository.ProductRepository;
import org.example.orders.web.dto.OrderDtos.CreateOrderRequest;
import org.example.orders.web.dto.OrderDtos.OrderItemRequest;
import org.example.orders.web.dto.OrderDtos.OrderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.example.orders.TestData.customer;
import static org.example.orders.TestData.order;
import static org.example.orders.TestData.product;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    private static final Requester ADMIN = Requester.admin("admin");
    private static final Requester ALICE = Requester.customer("alice");

    @Mock
    OrderRepository orderRepository;
    @Mock
    ProductRepository productRepository;
    @Mock
    CustomerRepository customerRepository;
    @InjectMocks
    OrderService orderService;

    Customer alice;
    Customer bob;

    @BeforeEach
    void setUp() {
        alice = customer(1L, "alice");
        bob = customer(2L, null);
    }

    @Nested
    class Create {

        @Test
        void decrementsStockAndComputesTotal() {
            Product keyboard = product(10L, "89.90", 5);
            Product mouse = product(11L, "24.99", 10);
            when(customerRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
            when(productRepository.findAllByIdForUpdate(Set.of(10L, 11L))).thenReturn(List.of(keyboard, mouse));
            when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

            OrderResponse response = orderService.create(new CreateOrderRequest(null, List.of(
                    new OrderItemRequest(10L, 1), new OrderItemRequest(11L, 2))), ALICE);

            assertThat(keyboard.getStock()).isEqualTo(4);
            assertThat(mouse.getStock()).isEqualTo(8);
            assertThat(response.status()).isEqualTo(OrderStatus.CREATED);
            assertThat(response.customerId()).isEqualTo(1L);
            assertThat(response.total()).isEqualByComparingTo("139.88");
            assertThat(response.items()).hasSize(2);
        }

        @Test
        void mergesDuplicateProductLines() {
            Product keyboard = product(10L, "10.00", 5);
            when(customerRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
            when(productRepository.findAllByIdForUpdate(Set.of(10L))).thenReturn(List.of(keyboard));
            when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

            OrderResponse response = orderService.create(new CreateOrderRequest(null, List.of(
                    new OrderItemRequest(10L, 2), new OrderItemRequest(10L, 3))), ALICE);

            assertThat(response.items()).singleElement()
                    .satisfies(item -> assertThat(item.quantity()).isEqualTo(5));
            assertThat(keyboard.getStock()).isZero();
            assertThat(response.total()).isEqualByComparingTo(new BigDecimal("50.00"));
        }

        @Test
        void failsWithoutTouchingStockWhenAnyLineIsShort() {
            Product keyboard = product(10L, "89.90", 5);
            Product cable = product(12L, "9.99", 1);
            when(customerRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
            when(productRepository.findAllByIdForUpdate(Set.of(10L, 12L))).thenReturn(List.of(keyboard, cable));

            assertThatThrownBy(() -> orderService.create(new CreateOrderRequest(null, List.of(
                    new OrderItemRequest(10L, 1), new OrderItemRequest(12L, 2))), ALICE))
                    .isInstanceOfSatisfying(InsufficientStockException.class, ex -> {
                        assertThat(ex.getProductId()).isEqualTo(12L);
                        assertThat(ex.getRequested()).isEqualTo(2);
                        assertThat(ex.getAvailable()).isEqualTo(1);
                    });

            assertThat(keyboard.getStock()).isEqualTo(5);
            assertThat(cable.getStock()).isEqualTo(1);
            verify(orderRepository, never()).save(any());
        }

        @Test
        void unknownProductIsNotFound() {
            when(customerRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
            when(productRepository.findAllByIdForUpdate(Set.of(99L))).thenReturn(List.of());

            assertThatThrownBy(() -> orderService.create(
                    new CreateOrderRequest(null, List.of(new OrderItemRequest(99L, 1))), ALICE))
                    .isInstanceOf(NotFoundException.class)
                    .hasMessageContaining("Product 99");
        }

        @Test
        void adminMustProvideCustomerId() {
            assertThatThrownBy(() -> orderService.create(
                    new CreateOrderRequest(null, List.of(new OrderItemRequest(10L, 1))), ADMIN))
                    .isInstanceOf(InvalidRequestException.class);
        }

        @Test
        void adminCanOrderForAnyCustomer() {
            Product keyboard = product(10L, "89.90", 5);
            when(customerRepository.findById(2L)).thenReturn(Optional.of(bob));
            when(productRepository.findAllByIdForUpdate(Set.of(10L))).thenReturn(List.of(keyboard));
            when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

            OrderResponse response = orderService.create(
                    new CreateOrderRequest(2L, List.of(new OrderItemRequest(10L, 1))), ADMIN);

            assertThat(response.customerId()).isEqualTo(2L);
        }

        @Test
        void customerCannotOrderForSomeoneElse() {
            when(customerRepository.findByUsername("alice")).thenReturn(Optional.of(alice));

            assertThatThrownBy(() -> orderService.create(
                    new CreateOrderRequest(2L, List.of(new OrderItemRequest(10L, 1))), ALICE))
                    .isInstanceOf(AccessDeniedException.class);
        }
    }

    @Nested
    class Read {

        @Test
        void customerSeesOwnOrder() {
            when(orderRepository.findWithItemsById(5L)).thenReturn(Optional.of(order(5L, alice, OrderStatus.CREATED)));

            assertThat(orderService.get(5L, ALICE).id()).isEqualTo(5L);
        }

        @Test
        void customerCannotSeeOthersOrder() {
            when(orderRepository.findWithItemsById(6L)).thenReturn(Optional.of(order(6L, bob, OrderStatus.PAID)));

            assertThatThrownBy(() -> orderService.get(6L, ALICE)).isInstanceOf(NotFoundException.class);
        }

        @Test
        void adminSeesAnyOrder() {
            when(orderRepository.findWithItemsById(6L)).thenReturn(Optional.of(order(6L, bob, OrderStatus.PAID)));

            assertThat(orderService.get(6L, ADMIN).customerId()).isEqualTo(2L);
        }

        @Test
        void customerListIsScopedToOwnOrders() {
            Pageable pageable = PageRequest.of(0, 20);
            when(customerRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
            when(orderRepository.findByCustomerIdAndStatus(1L, OrderStatus.CREATED, pageable))
                    .thenReturn(new PageImpl<>(List.of(order(5L, alice, OrderStatus.CREATED)), pageable, 1));

            var page = orderService.list(OrderStatus.CREATED, pageable, ALICE);

            assertThat(page.totalElements()).isEqualTo(1);
            assertThat(page.content()).extracting(OrderResponse::id).containsExactly(5L);
            verify(orderRepository, never()).findByStatus(any(), any());
        }

        @Test
        void adminListWithoutFilterReturnsAll() {
            Pageable pageable = PageRequest.of(0, 20);
            when(orderRepository.findAllBy(pageable)).thenReturn(new PageImpl<>(List.of(
                    order(5L, alice, OrderStatus.CREATED), order(6L, bob, OrderStatus.PAID)), pageable, 2));

            assertThat(orderService.list(null, pageable, ADMIN).content()).hasSize(2);
        }
    }

    @Nested
    class StatusChanges {

        @Test
        void cancelRestoresStock() {
            Product keyboard = product(10L, "89.90", 4);
            Order order = order(5L, alice, OrderStatus.PAID, keyboard, 2);
            when(orderRepository.findWithItemsById(5L)).thenReturn(Optional.of(order));

            OrderResponse response = orderService.cancel(5L, ALICE);

            assertThat(response.status()).isEqualTo(OrderStatus.CANCELLED);
            verify(productRepository).increaseStock(10L, 2);
            verify(orderRepository).saveAndFlush(order);
        }

        @Test
        void cannotCancelShippedOrder() {
            when(orderRepository.findWithItemsById(5L))
                    .thenReturn(Optional.of(order(5L, alice, OrderStatus.SHIPPED, product(10L, "1.00", 1), 1)));

            assertThatThrownBy(() -> orderService.cancel(5L, ALICE))
                    .isInstanceOf(InvalidStatusTransitionException.class);
            verify(productRepository, never()).increaseStock(anyLong(), anyInt());
        }

        @Test
        void adminMovesOrderAlongLifecycle() {
            Order order = order(5L, alice, OrderStatus.CREATED);
            when(orderRepository.findWithItemsById(5L)).thenReturn(Optional.of(order));

            assertThat(orderService.changeStatus(5L, OrderStatus.PAID, ADMIN).status()).isEqualTo(OrderStatus.PAID);
            assertThat(orderService.changeStatus(5L, OrderStatus.SHIPPED, ADMIN).status())
                    .isEqualTo(OrderStatus.SHIPPED);
        }

        @Test
        void invalidTransitionIsRejected() {
            when(orderRepository.findWithItemsById(5L)).thenReturn(Optional.of(order(5L, alice, OrderStatus.CREATED)));

            assertThatThrownBy(() -> orderService.changeStatus(5L, OrderStatus.SHIPPED, ADMIN))
                    .isInstanceOfSatisfying(InvalidStatusTransitionException.class, ex -> {
                        assertThat(ex.getFrom()).isEqualTo(OrderStatus.CREATED);
                        assertThat(ex.getTo()).isEqualTo(OrderStatus.SHIPPED);
                    });
        }

        @Test
        void customerCannotChangeStatus() {
            assertThatThrownBy(() -> orderService.changeStatus(5L, OrderStatus.PAID, ALICE))
                    .isInstanceOf(AccessDeniedException.class);
            verify(orderRepository, never()).findWithItemsById(any());
        }
    }
}

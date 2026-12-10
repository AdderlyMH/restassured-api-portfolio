package org.example.orders.service;

import org.example.orders.domain.Customer;
import org.example.orders.domain.Order;
import org.example.orders.domain.OrderItem;
import org.example.orders.domain.OrderStatus;
import org.example.orders.domain.Product;
import org.example.orders.error.InsufficientStockException;
import org.example.orders.error.InvalidRequestException;
import org.example.orders.error.NotFoundException;
import org.example.orders.repository.CustomerRepository;
import org.example.orders.repository.OrderRepository;
import org.example.orders.repository.ProductRepository;
import org.example.orders.web.dto.OrderDtos.CreateOrderRequest;
import org.example.orders.web.dto.OrderDtos.OrderItemRequest;
import org.example.orders.web.dto.OrderDtos.OrderResponse;
import org.example.orders.web.dto.PageResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class OrderService {

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final CustomerRepository customerRepository;

    public OrderService(OrderRepository orderRepository, ProductRepository productRepository,
                        CustomerRepository customerRepository) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.customerRepository = customerRepository;
    }

    /**
     * Creates an order and decrements stock in the same transaction. Products are row-locked, so concurrent
     * orders cannot oversell; if any line is short on stock nothing is changed and a 409 is returned.
     */
    @Transactional
    public OrderResponse create(CreateOrderRequest request, Requester requester) {
        Customer customer = resolveCustomerForNewOrder(request, requester);

        // Merge duplicate product lines; TreeMap keeps a stable (id) order matching the lock order.
        Map<Long, Integer> quantities = request.items().stream()
                .collect(Collectors.toMap(OrderItemRequest::productId, OrderItemRequest::quantity,
                        Integer::sum, TreeMap::new));

        Map<Long, Product> products = productRepository.findAllByIdForUpdate(quantities.keySet()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        quantities.forEach((productId, quantity) -> {
            Product product = products.get(productId);
            if (product == null) {
                throw new NotFoundException("Product", productId);
            }
            if (!product.hasStock(quantity)) {
                throw new InsufficientStockException(productId, quantity, product.getStock());
            }
        });

        Order order = new Order(customer);
        quantities.forEach((productId, quantity) -> {
            Product product = products.get(productId);
            product.decreaseStock(quantity);
            order.addItem(product, quantity);
        });
        return OrderResponse.from(orderRepository.save(order));
    }

    public OrderResponse get(Long id, Requester requester) {
        return OrderResponse.from(loadVisibleOrder(id, requester));
    }

    public PageResponse<OrderResponse> list(OrderStatus status, Pageable pageable, Requester requester) {
        Page<Order> page;
        if (requester.admin()) {
            page = status == null
                    ? orderRepository.findAllBy(pageable)
                    : orderRepository.findByStatus(status, pageable);
        } else {
            Long customerId = requireCustomerOf(requester).getId();
            page = status == null
                    ? orderRepository.findByCustomerId(customerId, pageable)
                    : orderRepository.findByCustomerIdAndStatus(customerId, status, pageable);
        }
        return PageResponse.from(page, OrderResponse::from);
    }

    /** Cancels an order the requester can see; stock of every line is put back. */
    @Transactional
    public OrderResponse cancel(Long id, Requester requester) {
        Order order = loadVisibleOrder(id, requester);
        applyStatus(order, OrderStatus.CANCELLED);
        return OrderResponse.from(order);
    }

    /** Admin-only status change following the order lifecycle. */
    @Transactional
    public OrderResponse changeStatus(Long id, OrderStatus target, Requester requester) {
        if (!requester.admin()) {
            throw new AccessDeniedException("Only administrators can change order status");
        }
        Order order = loadVisibleOrder(id, requester);
        applyStatus(order, target);
        return OrderResponse.from(order);
    }

    private void applyStatus(Order order, OrderStatus target) {
        order.changeStatus(target);
        if (target == OrderStatus.CANCELLED) {
            for (OrderItem item : order.getItems()) {
                productRepository.increaseStock(item.getProduct().getId(), item.getQuantity());
            }
        }
        // Flush now so a concurrent modification (optimistic @Version check) fails inside this call.
        orderRepository.saveAndFlush(order);
    }

    /** Customers only see their own orders; anyone else's order is reported as not found. */
    private Order loadVisibleOrder(Long id, Requester requester) {
        return orderRepository.findWithItemsById(id)
                .filter(order -> requester.admin() || requester.username().equals(order.getCustomer().getUsername()))
                .orElseThrow(() -> new NotFoundException("Order", id));
    }

    private Customer resolveCustomerForNewOrder(CreateOrderRequest request, Requester requester) {
        if (requester.admin()) {
            if (request.customerId() == null) {
                throw new InvalidRequestException("customerId is required when an administrator creates an order");
            }
            return customerRepository.findById(request.customerId())
                    .orElseThrow(() -> new NotFoundException("Customer", request.customerId()));
        }
        Customer own = requireCustomerOf(requester);
        if (request.customerId() != null && !request.customerId().equals(own.getId())) {
            throw new AccessDeniedException("Customers can only create orders for themselves");
        }
        return own;
    }

    private Customer requireCustomerOf(Requester requester) {
        return customerRepository.findByUsername(requester.username())
                .orElseThrow(() -> new AccessDeniedException(
                        "User %s has no customer profile".formatted(requester.username())));
    }
}

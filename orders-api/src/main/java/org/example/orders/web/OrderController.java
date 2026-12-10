package org.example.orders.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.example.orders.domain.OrderStatus;
import org.example.orders.service.OrderService;
import org.example.orders.service.Requester;
import org.example.orders.web.dto.OrderDtos.CreateOrderRequest;
import org.example.orders.web.dto.OrderDtos.OrderResponse;
import org.example.orders.web.dto.OrderDtos.UpdateOrderStatusRequest;
import org.example.orders.web.dto.PageResponse;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/orders")
@Tag(name = "Orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @Operation(summary = "Create an order; decrements stock atomically, 409 if stock is short")
    public ResponseEntity<OrderResponse> create(@Valid @RequestBody CreateOrderRequest request,
                                                Authentication authentication) {
        OrderResponse created = orderService.create(request, Requester.from(authentication));
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri()).body(created);
    }

    @GetMapping
    @Operation(summary = "List orders (customers see only their own), optionally filtered by status")
    public PageResponse<OrderResponse> list(
            @RequestParam(required = false) OrderStatus status,
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
            Pageable pageable,
            Authentication authentication) {
        return orderService.list(status, pageable, Requester.from(authentication));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an order by id")
    public OrderResponse get(@PathVariable Long id, Authentication authentication) {
        return orderService.get(id, Requester.from(authentication));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel an order (CREATED or PAID); restores stock")
    public OrderResponse cancel(@PathVariable Long id, Authentication authentication) {
        return orderService.cancel(id, Requester.from(authentication));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Change order status (admin): CREATED->PAID->SHIPPED, CREATED|PAID->CANCELLED")
    public OrderResponse changeStatus(@PathVariable Long id, @Valid @RequestBody UpdateOrderStatusRequest request,
                                      Authentication authentication) {
        return orderService.changeStatus(id, request.status(), Requester.from(authentication));
    }
}

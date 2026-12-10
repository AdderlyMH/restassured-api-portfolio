package org.example.orders.web;

import org.example.orders.domain.OrderStatus;
import org.example.orders.error.InsufficientStockException;
import org.example.orders.error.InvalidStatusTransitionException;
import org.example.orders.error.NotFoundException;
import org.example.orders.security.SecurityConfig;
import org.example.orders.service.OrderService;
import org.example.orders.service.Requester;
import org.example.orders.web.dto.OrderDtos.CreateOrderRequest;
import org.example.orders.web.dto.OrderDtos.OrderItemRequest;
import org.example.orders.web.dto.OrderDtos.OrderItemResponse;
import org.example.orders.web.dto.OrderDtos.OrderResponse;
import org.example.orders.web.dto.PageResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderController.class)
@Import(SecurityConfig.class)
class OrderControllerTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    OrderService orderService;

    private static OrderResponse sampleOrder(long id, OrderStatus status) {
        return new OrderResponse(id, 1L, status, new BigDecimal("139.88"), List.of(
                new OrderItemResponse(10L, "KB-001", "Mechanical Keyboard", 1, new BigDecimal("89.90"),
                        new BigDecimal("89.90")),
                new OrderItemResponse(11L, "MS-001", "Wireless Mouse", 2, new BigDecimal("24.99"),
                        new BigDecimal("49.98"))),
                NOW, NOW);
    }

    @Test
    void anonymousRequestGets401ProblemDetail() throws Exception {
        mvc.perform(get("/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"orders-api\""))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.instance").value("/orders"))
                .andExpect(jsonPath("$.title").value("Unauthorized"));
        verifyNoInteractions(orderService);
    }

    @Test
    void wrongPasswordGets401() throws Exception {
        mvc.perform(get("/orders").with(httpBasic("alice", "wrong")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("https://api.example.org/problems/unauthorized"));
    }

    @Test
    void createReturns201WithLocation() throws Exception {
        when(orderService.create(any(), any())).thenReturn(sampleOrder(7L, OrderStatus.CREATED));

        mvc.perform(post("/orders").with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items":[{"productId":10,"quantity":1},{"productId":11,"quantity":2}]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/orders/7")))
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.total").value(139.88))
                .andExpect(jsonPath("$.items.length()").value(2));

        verify(orderService).create(
                eq(new CreateOrderRequest(null, List.of(new OrderItemRequest(10L, 1), new OrderItemRequest(11L, 2)))),
                eq(Requester.customer("alice")));
    }

    @Test
    void invalidBodyReturns400WithFieldErrors() throws Exception {
        mvc.perform(post("/orders").with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items":[{"productId":null,"quantity":0}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[*].field").value(
                        org.hamcrest.Matchers.containsInAnyOrder("items[0].productId", "items[0].quantity")));
        verifyNoInteractions(orderService);
    }

    @Test
    void emptyItemsReturns400() throws Exception {
        mvc.perform(post("/orders").with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items"));
    }

    @Test
    void malformedJsonReturns400ProblemDetail() throws Exception {
        mvc.perform(post("/orders").with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\": ["))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void insufficientStockReturns409ProblemDetail() throws Exception {
        when(orderService.create(any(), any())).thenThrow(new InsufficientStockException(12L, 5, 3));

        mvc.perform(post("/orders").with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"productId\":12,\"quantity\":5}]}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://api.example.org/problems/insufficient-stock"))
                .andExpect(jsonPath("$.title").value("Insufficient stock"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.productId").value(12))
                .andExpect(jsonPath("$.requested").value(5))
                .andExpect(jsonPath("$.available").value(3))
                .andExpect(jsonPath("$.instance").value("/orders"));
    }

    @Test
    void listPassesStatusFilterAndPaging() throws Exception {
        when(orderService.list(eq(OrderStatus.PAID), any(), any()))
                .thenReturn(new PageResponse<>(List.of(sampleOrder(3L, OrderStatus.PAID)), 1, 5, 6, 2, "total: ASC"));

        mvc.perform(get("/orders").with(httpBasic("admin", "admin123"))
                        .param("status", "PAID").param("page", "1").param("size", "5").param("sort", "total,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("PAID"))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalElements").value(6));

        verify(orderService).list(eq(OrderStatus.PAID), argThat((Pageable p) -> {
            assertThat(p.getPageNumber()).isEqualTo(1);
            assertThat(p.getPageSize()).isEqualTo(5);
            assertThat(p.getSort().getOrderFor("total")).isNotNull()
                    .extracting(Sort.Order::getDirection).isEqualTo(Sort.Direction.ASC);
            return true;
        }), eq(Requester.admin("admin")));
    }

    @Test
    void listDefaultsToNewestFirst() throws Exception {
        when(orderService.list(any(), any(), any())).thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0, ""));

        mvc.perform(get("/orders").with(httpBasic("alice", "alice123"))).andExpect(status().isOk());

        verify(orderService).list(eq(null), argThat((Pageable p) ->
                p.getPageSize() == 20 && p.getSort().getOrderFor("createdAt") != null
                        && p.getSort().getOrderFor("createdAt").isDescending()), eq(Requester.customer("alice")));
    }

    @Test
    void unknownStatusFilterReturns400() throws Exception {
        mvc.perform(get("/orders").with(httpBasic("admin", "admin123")).param("status", "LOST"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void getUnknownOrderReturns404() throws Exception {
        when(orderService.get(eq(99L), any())).thenThrow(new NotFoundException("Order", 99L));

        mvc.perform(get("/orders/99").with(httpBasic("alice", "alice123")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order 99 not found"));
    }

    @Test
    void customerCanCancelOwnOrder() throws Exception {
        when(orderService.cancel(5L, Requester.customer("alice"))).thenReturn(sampleOrder(5L, OrderStatus.CANCELLED));

        mvc.perform(post("/orders/5/cancel").with(httpBasic("alice", "alice123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void cancellingShippedOrderReturns409() throws Exception {
        when(orderService.cancel(eq(5L), any()))
                .thenThrow(new InvalidStatusTransitionException(5L, OrderStatus.SHIPPED, OrderStatus.CANCELLED));

        mvc.perform(post("/orders/5/cancel").with(httpBasic("alice", "alice123")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.currentStatus").value("SHIPPED"))
                .andExpect(jsonPath("$.requestedStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.allowedTransitions").isEmpty());
    }

    @Test
    void adminCanPatchStatus() throws Exception {
        when(orderService.changeStatus(5L, OrderStatus.PAID, Requester.admin("admin")))
                .thenReturn(sampleOrder(5L, OrderStatus.PAID));

        mvc.perform(patch("/orders/5/status").with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PAID\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    void customerCannotPatchStatus() throws Exception {
        mvc.perform(patch("/orders/5/status").with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SHIPPED\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"));
        verifyNoInteractions(orderService);
    }

    @Test
    void patchStatusRequiresStatus() throws Exception {
        mvc.perform(patch("/orders/5/status").with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("status"));
    }

    @Test
    void patchWithUnknownStatusValueReturns400() throws Exception {
        mvc.perform(patch("/orders/5/status").with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOST\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}

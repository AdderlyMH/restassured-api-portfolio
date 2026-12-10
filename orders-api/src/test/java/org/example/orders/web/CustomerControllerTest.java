package org.example.orders.web;

import org.example.orders.error.DuplicateResourceException;
import org.example.orders.error.NotFoundException;
import org.example.orders.security.SecurityConfig;
import org.example.orders.service.CustomerService;
import org.example.orders.service.Requester;
import org.example.orders.web.dto.CustomerDtos.CustomerResponse;
import org.example.orders.web.dto.PageResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CustomerController.class)
@Import(SecurityConfig.class)
class CustomerControllerTest {

    private static final Instant CREATED = Instant.parse("2026-12-01T10:00:00Z");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CustomerService customerService;

    @Test
    void adminCreatesCustomer() throws Exception {
        when(customerService.create(any()))
                .thenReturn(new CustomerResponse(3L, "Carol", "carol@example.com", null, CREATED));

        mvc.perform(post("/customers").with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Carol\",\"email\":\"carol@example.com\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/customers/3")))
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.email").value("carol@example.com"));
    }

    @Test
    void invalidEmailReturns400() throws Exception {
        mvc.perform(post("/customers").with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Carol\",\"email\":\"not-an-email\",\"username\":\"Bad Name\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("email"))
                .andExpect(jsonPath("$.errors[1].field").value("username"));
        verifyNoInteractions(customerService);
    }

    @Test
    void duplicateEmailReturns409() throws Exception {
        when(customerService.create(any()))
                .thenThrow(new DuplicateResourceException("A customer with email alice@example.com already exists"));

        mvc.perform(post("/customers").with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Alice\",\"email\":\"alice@example.com\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void customerCannotListCustomers() throws Exception {
        mvc.perform(get("/customers").with(httpBasic("alice", "alice123")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(customerService);
    }

    @Test
    void adminListsCustomers() throws Exception {
        when(customerService.list(any())).thenReturn(new PageResponse<>(List.of(
                new CustomerResponse(1L, "Alice Smith", "alice@example.com", "alice", CREATED)), 0, 20, 1, 1, "id: ASC"));

        mvc.perform(get("/customers").with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].username").value("alice"));
    }

    @Test
    void meReturnsOwnProfile() throws Exception {
        when(customerService.getCurrent(Requester.customer("alice")))
                .thenReturn(new CustomerResponse(1L, "Alice Smith", "alice@example.com", "alice", CREATED));

        mvc.perform(get("/customers/me").with(httpBasic("alice", "alice123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    void otherCustomerLooksLikeNotFound() throws Exception {
        when(customerService.get(eq(2L), eq(Requester.customer("alice"))))
                .thenThrow(new NotFoundException("Customer", 2L));

        mvc.perform(get("/customers/2").with(httpBasic("alice", "alice123")))
                .andExpect(status().isNotFound());
    }
}

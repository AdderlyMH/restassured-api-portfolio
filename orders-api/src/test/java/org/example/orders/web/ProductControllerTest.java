package org.example.orders.web;

import org.example.orders.error.DuplicateResourceException;
import org.example.orders.error.NotFoundException;
import org.example.orders.security.SecurityConfig;
import org.example.orders.service.ProductService;
import org.example.orders.web.dto.PageResponse;
import org.example.orders.web.dto.ProductDtos.CreateProductRequest;
import org.example.orders.web.dto.ProductDtos.ProductResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProductController.class)
@Import(SecurityConfig.class)
class ProductControllerTest {

    private static final String VALID_BODY = """
            {"sku":"KB-002","name":"Compact Keyboard","price":59.90,"stock":12}
            """;

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ProductService productService;

    private static ProductResponse keyboard() {
        return new ProductResponse(6L, "KB-002", "Compact Keyboard", new BigDecimal("59.90"), 12,
                Instant.parse("2026-12-01T10:00:00Z"));
    }

    @Test
    void adminCreatesProduct() throws Exception {
        when(productService.create(any())).thenReturn(keyboard());

        mvc.perform(post("/products").with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/products/6")))
                .andExpect(jsonPath("$.sku").value("KB-002"))
                .andExpect(jsonPath("$.price").value(59.90))
                .andExpect(jsonPath("$.createdAt").value("2026-12-01T10:00:00Z"));

        verify(productService).create(
                new CreateProductRequest("KB-002", "Compact Keyboard", new BigDecimal("59.90"), 12));
    }

    @Test
    void customerCannotCreateProduct() throws Exception {
        mvc.perform(post("/products").with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(productService);
    }

    @Test
    void invalidProductReturns400WithAllFieldErrors() throws Exception {
        mvc.perform(post("/products").with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"bad sku","name":"","price":0,"stock":-1}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("sku", "name", "price", "stock")));
    }

    @Test
    void duplicateSkuReturns409() throws Exception {
        when(productService.create(any())).thenThrow(new DuplicateResourceException("A product with SKU KB-002 already exists"));

        mvc.perform(post("/products").with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Resource already exists"));
    }

    @Test
    void anyAuthenticatedUserCanListProducts() throws Exception {
        when(productService.list(any())).thenReturn(new PageResponse<>(List.of(keyboard()), 0, 20, 1, 1, "id: ASC"));

        mvc.perform(get("/products").with(httpBasic("alice", "alice123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(6))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void unknownProductReturns404ProblemDetail() throws Exception {
        when(productService.get(404L)).thenThrow(new NotFoundException("Product", 404L));

        mvc.perform(get("/products/404").with(httpBasic("alice", "alice123")))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://api.example.org/problems/not-found"))
                .andExpect(jsonPath("$.detail").value("Product 404 not found"));
    }

    @Test
    void nonNumericIdReturns400() throws Exception {
        mvc.perform(get("/products/abc").with(httpBasic("alice", "alice123")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}

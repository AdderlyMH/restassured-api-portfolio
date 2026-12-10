package org.example.orders.service;

import org.example.orders.domain.Product;
import org.example.orders.error.DuplicateResourceException;
import org.example.orders.error.NotFoundException;
import org.example.orders.repository.ProductRepository;
import org.example.orders.web.dto.ProductDtos.CreateProductRequest;
import org.example.orders.web.dto.ProductDtos.ProductResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.example.orders.TestData.product;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    ProductRepository productRepository;
    @InjectMocks
    ProductService productService;

    @Test
    void createsProduct() {
        when(productRepository.existsBySkuIgnoreCase("KB-002")).thenReturn(false);
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductResponse response = productService.create(
                new CreateProductRequest("KB-002", "  Keyboard  ", new BigDecimal("49.99"), 7));

        assertThat(response.sku()).isEqualTo("KB-002");
        assertThat(response.name()).isEqualTo("Keyboard");
        assertThat(response.price()).isEqualByComparingTo("49.99");
        assertThat(response.stock()).isEqualTo(7);
    }

    @Test
    void rejectsDuplicateSku() {
        when(productRepository.existsBySkuIgnoreCase("KB-001")).thenReturn(true);

        assertThatThrownBy(() -> productService.create(
                new CreateProductRequest("KB-001", "Keyboard", BigDecimal.TEN, 1)))
                .isInstanceOf(DuplicateResourceException.class);
        verify(productRepository, never()).save(any());
    }

    @Test
    void getUnknownProductIsNotFound() {
        when(productRepository.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.get(42L))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Product 42 not found");
    }

    @Test
    void listMapsPage() {
        var pageable = PageRequest.of(0, 2);
        when(productRepository.findAll(pageable))
                .thenReturn(new PageImpl<>(List.of(product(1L, "1.00", 1), product(2L, "2.00", 2)), pageable, 5));

        var page = productService.list(pageable);

        assertThat(page.content()).extracting(ProductResponse::id).containsExactly(1L, 2L);
        assertThat(page.totalElements()).isEqualTo(5);
        assertThat(page.totalPages()).isEqualTo(3);
    }
}

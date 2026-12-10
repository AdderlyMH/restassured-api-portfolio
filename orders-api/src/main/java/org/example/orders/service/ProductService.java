package org.example.orders.service;

import org.example.orders.domain.Product;
import org.example.orders.error.DuplicateResourceException;
import org.example.orders.error.NotFoundException;
import org.example.orders.repository.ProductRepository;
import org.example.orders.web.dto.PageResponse;
import org.example.orders.web.dto.ProductDtos.CreateProductRequest;
import org.example.orders.web.dto.ProductDtos.ProductResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ProductService {

    private final ProductRepository productRepository;

    public ProductService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    @Transactional
    public ProductResponse create(CreateProductRequest request) {
        if (productRepository.existsBySkuIgnoreCase(request.sku())) {
            throw new DuplicateResourceException("A product with SKU %s already exists".formatted(request.sku()));
        }
        Product product = new Product(request.sku(), request.name().trim(), request.price(), request.stock());
        return ProductResponse.from(productRepository.save(product));
    }

    public ProductResponse get(Long id) {
        return productRepository.findById(id)
                .map(ProductResponse::from)
                .orElseThrow(() -> new NotFoundException("Product", id));
    }

    public PageResponse<ProductResponse> list(Pageable pageable) {
        return PageResponse.from(productRepository.findAll(pageable), ProductResponse::from);
    }
}

package com.nexus.api.product.service;

import com.nexus.api.product.domain.Product;
import com.nexus.api.product.dto.CreateProductRequest;
import com.nexus.api.product.dto.ProductResponse;
import com.nexus.api.product.dto.UpdateProductRequest;
import com.nexus.api.product.repository.ProductRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.UUID;

@Service
@Validated
@Transactional(readOnly = true)
public class ProductService {
    private final ProductRepository products;

    public ProductService(ProductRepository products) {
        this.products = products;
    }

    @Transactional
    public ProductResponse create(@NotNull @Valid CreateProductRequest request) {
        String sku = request.sku().strip();
        if (products.existsBySkuIgnoreCase(sku)) {
            throw new DuplicateSkuException(sku);
        }
        Product product = new Product(sku, request.name().strip(), request.description(),
                request.unitPrice(), request.currency());
        try {
            return ProductResponse.from(products.saveAndFlush(product));
        } catch (DataIntegrityViolationException ex) {
            // Concurrent inserts can both pass the existence check.
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && "uk_products_sku_ci".equals(violation.getConstraintName())) {
                throw new DuplicateSkuException(sku);
            }
            throw ex;
        }
    }

    public ProductResponse get(UUID id) {
        return ProductResponse.from(requireProduct(id));
    }

    public Page<ProductResponse> list(boolean active, Pageable pageable) {
        return products.findAllByActive(active, pageable).map(ProductResponse::from);
    }

    @Transactional
    public ProductResponse update(UUID id, @NotNull @Valid UpdateProductRequest request) {
        Product product = requireProduct(id);
        product.updateDetails(request.name().strip(), request.description(),
                request.unitPrice(), request.currency());
        products.flush();
        return ProductResponse.from(product);
    }

    @Transactional
    public ProductResponse setActive(UUID id, boolean active) {
        Product product = requireProduct(id);
        if (active) {
            product.activate();
        } else {
            product.deactivate();
        }
        products.flush();
        return ProductResponse.from(product);
    }

    private Product requireProduct(UUID id) {
        return products.findById(id).orElseThrow(() -> new ProductNotFoundException(id));
    }
}

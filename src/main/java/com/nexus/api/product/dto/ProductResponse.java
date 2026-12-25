package com.nexus.api.product.dto;

import com.nexus.api.product.domain.Product;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ProductResponse(
        UUID id, String sku, String name, String description,
        BigDecimal unitPrice, String currency, boolean active,
        Instant createdAt, Instant updatedAt
) {
    public static ProductResponse from(Product product) {
        return new ProductResponse(
                product.getId(), product.getSku(), product.getName(), product.getDescription(),
                product.getUnitPrice(), product.getCurrency(), product.isActive(),
                product.getCreatedAt(), product.getUpdatedAt());
    }
}

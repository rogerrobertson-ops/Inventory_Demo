package io.github.rogerrobertson.inventory.web.dto;

import io.github.rogerrobertson.inventory.domain.Product;

import java.math.BigDecimal;
import java.time.Instant;

public record ProductResponse(
        Long id,
        String sku,
        String name,
        String description,
        BigDecimal unitPrice,
        int quantityOnHand,
        int reorderLevel,
        boolean lowStock,
        Instant createdAt,
        Instant updatedAt) {

    public static ProductResponse from(Product product) {
        return new ProductResponse(
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getDescription(),
                product.getUnitPrice(),
                product.getQuantityOnHand(),
                product.getReorderLevel(),
                product.isLowStock(),
                product.getCreatedAt(),
                product.getUpdatedAt());
    }
}

package io.github.rogerrobertson.inventory.web.dto;

import io.github.rogerrobertson.inventory.domain.MovementType;
import io.github.rogerrobertson.inventory.domain.StockMovement;

import java.time.Instant;

public record StockMovementResponse(
        Long id,
        Long productId,
        MovementType type,
        int quantity,
        int quantityAfter,
        String reference,
        Instant createdAt) {

    public static StockMovementResponse from(StockMovement movement) {
        return new StockMovementResponse(
                movement.getId(),
                movement.getProduct().getId(),
                movement.getType(),
                movement.getQuantity(),
                movement.getQuantityAfter(),
                movement.getReference(),
                movement.getCreatedAt());
    }
}

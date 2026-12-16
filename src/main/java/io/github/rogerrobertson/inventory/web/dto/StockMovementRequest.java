package io.github.rogerrobertson.inventory.web.dto;

import io.github.rogerrobertson.inventory.domain.MovementType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * @param quantity units moved: positive for RECEIPT and SHIPMENT, signed for ADJUSTMENT
 * @param reference optional external reference, such as a purchase order or order number
 */
public record StockMovementRequest(
        @NotNull MovementType type,
        @NotNull Integer quantity,
        @Size(max = 100) String reference) {
}

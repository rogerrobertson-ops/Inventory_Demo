package io.github.rogerrobertson.inventory.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Updates a product's details. The SKU is fixed and stock only changes through stock movements. */
public record UpdateProductRequest(
        @NotBlank @Size(max = 200) String name,

        @Size(max = 2000) String description,

        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,

        @NotNull @PositiveOrZero Integer reorderLevel) {
}

package io.github.rogerrobertson.inventory.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * @param initialQuantity opening stock; when above zero it is recorded as a RECEIPT movement
 */
public record CreateProductRequest(
        @NotBlank
        @Size(max = 64)
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9-]*$", message = "may only contain letters, digits and hyphens")
        String sku,

        @NotBlank @Size(max = 200) String name,

        @Size(max = 2000) String description,

        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,

        @PositiveOrZero Integer initialQuantity,

        @NotNull @PositiveOrZero Integer reorderLevel) {
}

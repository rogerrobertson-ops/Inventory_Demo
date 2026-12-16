package io.github.rogerrobertson.inventory.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductTest {

    private Product product(int reorderLevel) {
        return new Product("SKU-1", "Widget", null, new BigDecimal("9.99"), reorderLevel);
    }

    @Test
    void startsWithNoStock() {
        assertThat(product(0).getQuantityOnHand()).isZero();
    }

    @Test
    void receiptsAndShipmentsChangeStockOnHand() {
        Product product = product(0);

        assertThat(product.applyMovement(10)).isEqualTo(10);
        assertThat(product.applyMovement(-4)).isEqualTo(6);
        assertThat(product.getQuantityOnHand()).isEqualTo(6);
    }

    @Test
    void cannotShipMoreThanIsOnHand() {
        Product product = product(0);
        product.applyMovement(3);

        assertThatThrownBy(() -> product.applyMovement(-5))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("3 available, 5 requested");
        assertThat(product.getQuantityOnHand()).isEqualTo(3);
    }

    @Test
    void isLowStockAtOrBelowReorderLevel() {
        Product product = product(5);
        product.applyMovement(6);
        assertThat(product.isLowStock()).isFalse();

        product.applyMovement(-1);
        assertThat(product.isLowStock()).isTrue();
    }

    @Test
    void rejectsNegativeReorderLevel() {
        assertThatThrownBy(() -> product(-1)).isInstanceOf(IllegalArgumentException.class);
    }
}

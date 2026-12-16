package io.github.rogerrobertson.inventory.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MovementTypeTest {

    @Test
    void receiptAddsAndShipmentRemoves() {
        assertThat(MovementType.RECEIPT.toDelta(7)).isEqualTo(7);
        assertThat(MovementType.SHIPMENT.toDelta(7)).isEqualTo(-7);
    }

    @Test
    void adjustmentKeepsItsSign() {
        assertThat(MovementType.ADJUSTMENT.toDelta(-2)).isEqualTo(-2);
        assertThat(MovementType.ADJUSTMENT.toDelta(3)).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void receiptAndShipmentNeedAPositiveQuantity(int quantity) {
        assertThatThrownBy(() -> MovementType.RECEIPT.toDelta(quantity))
                .isInstanceOf(InvalidStockMovementException.class);
        assertThatThrownBy(() -> MovementType.SHIPMENT.toDelta(quantity))
                .isInstanceOf(InvalidStockMovementException.class);
    }

    @Test
    void adjustmentCannotBeZero() {
        assertThatThrownBy(() -> MovementType.ADJUSTMENT.toDelta(0))
                .isInstanceOf(InvalidStockMovementException.class);
    }
}

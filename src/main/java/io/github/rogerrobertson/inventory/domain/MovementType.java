package io.github.rogerrobertson.inventory.domain;

/**
 * Why stock moved.
 * <ul>
 *   <li>{@link #RECEIPT}: goods arrived, for example a purchase order delivery. Always increases stock.</li>
 *   <li>{@link #SHIPMENT}: goods left, for example a customer order. Always decreases stock.</li>
 *   <li>{@link #ADJUSTMENT}: a correction after a stock count, damage or loss. Can go either way.</li>
 * </ul>
 */
public enum MovementType {
    RECEIPT,
    SHIPMENT,
    ADJUSTMENT;

    /**
     * Turns the quantity a client sends into the signed change applied to stock on hand.
     *
     * @throws InvalidStockMovementException if the quantity does not make sense for this type
     */
    public int toDelta(int quantity) {
        return switch (this) {
            case RECEIPT -> requirePositive(quantity);
            case SHIPMENT -> -requirePositive(quantity);
            case ADJUSTMENT -> {
                if (quantity == 0) {
                    throw new InvalidStockMovementException("An adjustment must change stock: quantity cannot be 0");
                }
                yield quantity;
            }
        };
    }

    private int requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new InvalidStockMovementException(
                    "Quantity for a " + name() + " must be greater than 0 (use ADJUSTMENT for corrections)");
        }
        return quantity;
    }
}

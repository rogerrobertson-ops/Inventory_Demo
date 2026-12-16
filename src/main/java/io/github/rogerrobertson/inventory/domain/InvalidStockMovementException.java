package io.github.rogerrobertson.inventory.domain;

public class InvalidStockMovementException extends RuntimeException {

    public InvalidStockMovementException(String message) {
        super(message);
    }
}

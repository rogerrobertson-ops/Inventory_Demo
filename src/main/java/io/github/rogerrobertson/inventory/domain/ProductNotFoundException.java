package io.github.rogerrobertson.inventory.domain;

public class ProductNotFoundException extends RuntimeException {

    public ProductNotFoundException(long id) {
        super("No product with id " + id);
    }
}

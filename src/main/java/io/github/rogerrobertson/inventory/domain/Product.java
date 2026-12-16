package io.github.rogerrobertson.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A stock-keeping unit. Stock on hand is never set directly: it only changes through
 * {@link #applyMovement(int)}, so every change is backed by a {@link StockMovement} record.
 */
@Entity
@Table(name = "product")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64, updatable = false)
    private String sku;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "quantity_on_hand", nullable = false)
    private int quantityOnHand;

    @Column(name = "reorder_level", nullable = false)
    private int reorderLevel;

    /** Optimistic locking: two concurrent stock updates cannot silently overwrite each other. */
    @Version
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Product() {
        // for JPA
    }

    public Product(String sku, String name, String description, BigDecimal unitPrice, int reorderLevel) {
        this.sku = Objects.requireNonNull(sku, "sku");
        this.quantityOnHand = 0;
        updateDetails(name, description, unitPrice, reorderLevel);
    }

    public void updateDetails(String name, String description, BigDecimal unitPrice, int reorderLevel) {
        if (reorderLevel < 0) {
            throw new IllegalArgumentException("reorderLevel cannot be negative");
        }
        this.name = Objects.requireNonNull(name, "name");
        this.description = description;
        this.unitPrice = Objects.requireNonNull(unitPrice, "unitPrice");
        this.reorderLevel = reorderLevel;
    }

    /**
     * Applies a signed change to stock on hand.
     *
     * @return the new quantity on hand
     * @throws InsufficientStockException if the change would take stock below zero
     */
    public int applyMovement(int delta) {
        int newQuantity = quantityOnHand + delta;
        if (newQuantity < 0) {
            throw new InsufficientStockException(sku, quantityOnHand, -delta);
        }
        quantityOnHand = newQuantity;
        return newQuantity;
    }

    public boolean isLowStock() {
        return quantityOnHand <= reorderLevel;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public int getQuantityOnHand() {
        return quantityOnHand;
    }

    public int getReorderLevel() {
        return reorderLevel;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}

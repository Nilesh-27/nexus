package com.nexus.api.inventory;

import jakarta.persistence.*;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "inventory")
public class Inventory {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "warehouse_code", nullable = false, updatable = false, length = 64)
    private String warehouseCode;

    @Column(name = "on_hand", nullable = false)
    private long onHand;

    @Column(nullable = false)
    private long reserved;

    @Version
    private Long version;

    protected Inventory() {}

    public Inventory(UUID productId, String warehouseCode) {
        this.productId = Objects.requireNonNull(productId);
        this.warehouseCode = warehouseCode.strip().toUpperCase(Locale.ROOT);
        if (this.warehouseCode.isEmpty() || this.warehouseCode.length() > 64) {
            throw new IllegalArgumentException("Warehouse code must contain 1 to 64 characters");
        }
    }

    public long available() {
        return onHand - reserved;
    }

    public void receive(long units) {
        requirePositive(units);
        if (units > Long.MAX_VALUE - onHand) {
            throw new StockConflictException("Stock exceeds the maximum supported quantity");
        }
        onHand += units;
    }

    public void reserve(long units) {
        requirePositive(units);
        if (units > available()) {
            throw new StockConflictException("Insufficient available stock");
        }
        reserved += units;
    }

    public void release(long units) {
        requirePositive(units);
        if (units > reserved) {
            throw new StockConflictException("Cannot release more than reserved");
        }
        reserved -= units;
    }

    private static void requirePositive(long units) {
        if (units <= 0) {
            throw new IllegalArgumentException("Units must be positive");
        }
    }

    public UUID getProductId() {
        return productId;
    }

    public String getWarehouseCode() {
        return warehouseCode;
    }

    public long getOnHand() {
        return onHand;
    }

    public long getReserved() {
        return reserved;
    }
}

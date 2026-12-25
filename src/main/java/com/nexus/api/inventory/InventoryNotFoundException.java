package com.nexus.api.inventory;

public class InventoryNotFoundException extends RuntimeException {
    public InventoryNotFoundException() {
        super("No inventory for this product and warehouse");
    }
}

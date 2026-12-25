package com.nexus.api.inventory;

public class StockConflictException extends IllegalStateException {
    public StockConflictException(String message) {
        super(message);
    }
}

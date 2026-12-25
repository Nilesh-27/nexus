package com.nexus.api.inventory.dto;

import com.nexus.api.inventory.Inventory;
import java.util.UUID;

public record InventoryResponse(
        UUID productId,
        String warehouseCode,
        long onHand,
        long reserved,
        long available
) {
    public static InventoryResponse from(Inventory stock) {
        return new InventoryResponse(stock.getProductId(), stock.getWarehouseCode(),
                stock.getOnHand(), stock.getReserved(), stock.available());
    }
}

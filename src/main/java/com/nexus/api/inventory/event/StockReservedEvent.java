package com.nexus.api.inventory.event;

import java.util.UUID;

public record StockReservedEvent(
        UUID productId,
        String warehouseCode,
        long quantity
) {}
package com.nexus.api.inventory.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record StockRequest(
        @NotNull UUID productId,
        @NotBlank @Size(max = 64) String warehouseCode,
        @Positive long quantity
) {}

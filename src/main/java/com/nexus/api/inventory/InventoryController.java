package com.nexus.api.inventory;

import com.nexus.api.inventory.dto.InventoryResponse;
import com.nexus.api.inventory.dto.StockRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/inventory")
@Tag(name = "Inventory")
public class InventoryController {
    private final InventoryService service;

    public InventoryController(InventoryService service) {
        this.service = service;
    }

    @PostMapping("/receive")
    @Operation(summary = "Receive stock, creating the warehouse balance on first receipt")
    public InventoryResponse receive(@Valid @RequestBody StockRequest request) {
        return service.receive(request);
    }

    @GetMapping("/availability")
    @Operation(summary = "Check on-hand, reserved and available stock")
    public InventoryResponse availability(@RequestParam UUID productId, @RequestParam String warehouseCode) {
        return service.availability(productId, warehouseCode);
    }

    @GetMapping("/products/{productId}")
    @Operation(summary = "List balances for a product ordered by warehouse code")
    public List<InventoryResponse> balancesForProduct(@PathVariable UUID productId) {
        return service.balancesForProduct(productId);
    }

    @PostMapping("/reserve")
    @Operation(summary = "Reserve available units")
    public InventoryResponse reserve(@Valid @RequestBody StockRequest request) {
        return service.reserve(request);
    }

    @PostMapping("/release")
    @Operation(summary = "Return reserved units to available stock")
    public InventoryResponse release(@Valid @RequestBody StockRequest request) {
        return service.release(request);
    }
}

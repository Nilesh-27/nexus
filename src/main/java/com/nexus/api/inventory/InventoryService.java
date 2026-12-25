package com.nexus.api.inventory;

import com.nexus.api.inventory.dto.InventoryResponse;
import com.nexus.api.inventory.dto.StockRequest;
import com.nexus.api.product.repository.ProductRepository;
import com.nexus.api.product.service.ProductNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@Validated
@Transactional
public class InventoryService {
    private final InventoryRepository inventory;
    private final ProductRepository products;

    public InventoryService(InventoryRepository inventory, ProductRepository products) {
        this.inventory = inventory;
        this.products = products;
    }

    public InventoryResponse receive(@Valid StockRequest request) {
        UUID id = request.productId();
        String code = request.warehouseCode().strip();
        Inventory stock = inventory.findByProductIdAndWarehouseCodeIgnoreCase(id, code)
                .orElseGet(() -> {
                    if (!products.existsById(id)) {
                        throw new ProductNotFoundException(id);
                    }
                    return new Inventory(id, code);
                });
        stock.receive(request.quantity());
        try {
            return InventoryResponse.from(inventory.saveAndFlush(stock));
        } catch (DataIntegrityViolationException ex) {
            // Two first receipts can race before either inventory row exists.
            if (ex.getCause() instanceof org.hibernate.exception.ConstraintViolationException violation
                    && "23505".equals(violation.getSQLState())) {
                throw new StockConflictException("Inventory was created concurrently. Retry the receipt.");
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public InventoryResponse availability(UUID productId, @NotBlank @Size(max = 64) String warehouseCode) {
        return InventoryResponse.from(requireStock(productId, warehouseCode));
    }

    @Transactional(readOnly = true)
    public List<InventoryResponse> balancesForProduct(UUID productId) {
        if (!products.existsById(productId)) {
            throw new ProductNotFoundException(productId);
        }
        return inventory.findAllByProductId(productId).stream()
                .map(InventoryResponse::from)
                .sorted(Comparator.comparing(InventoryResponse::warehouseCode))
                .toList();
    }

    public InventoryResponse reserve(@Valid StockRequest request) {
        Inventory stock = requireStock(request.productId(), request.warehouseCode());
        stock.reserve(request.quantity());
        return InventoryResponse.from(stock);
    }

    public InventoryResponse release(@Valid StockRequest request) {
        Inventory stock = requireStock(request.productId(), request.warehouseCode());
        stock.release(request.quantity());
        return InventoryResponse.from(stock);
    }

    private Inventory requireStock(UUID productId, String warehouseCode) {
        return inventory.findByProductIdAndWarehouseCodeIgnoreCase(productId, warehouseCode.strip())
                .orElseThrow(InventoryNotFoundException::new);
    }
}

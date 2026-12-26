package com.nexus.api.inventory;

import com.nexus.api.inventory.InventoryReceipts.Operation;
import com.nexus.api.inventory.dto.InventoryResponse;
import com.nexus.api.inventory.dto.StockRequest;
import com.nexus.api.inventory.event.StockReservedEvent;
import com.nexus.api.product.repository.ProductRepository;
import com.nexus.api.product.service.ProductNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.resilience.annotation.Retryable;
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
    private final InventoryReceipts receipts;
    private final ApplicationEventPublisher events;

    public InventoryService(InventoryRepository inventory, ProductRepository products,
                            InventoryReceipts receipts, ApplicationEventPublisher events) {
        this.events = events;
        this.receipts = receipts;
        this.inventory = inventory;
        this.products = products;
    }

    public InventoryResponse receive(UUID key, @Valid StockRequest request) {
        return applyOnce(key, Operation.RECEIVE, request);
    }

    private InventoryResponse receiveStock(StockRequest request) {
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
    public long totalAvailableStock(UUID productId) {
        try {
            return stockForProduct(productId).stream()
                    .mapToLong(Inventory::available)
                    .reduce(0L, Math::addExact);
        } catch (ArithmeticException ex) {
            throw new StockConflictException("Total available stock exceeds the supported range");
        }
    }

    private List<Inventory> stockForProduct(UUID productId) {
        if (!products.existsById(productId)) {
            throw new ProductNotFoundException(productId);
        }
        return inventory.findAllByProductId(productId);
    }

    @Transactional(readOnly = true)
    public List<InventoryResponse> balancesForProduct(UUID productId) {
        return stockForProduct(productId).stream()
                .map(InventoryResponse::from)
                .sorted(Comparator.comparing(InventoryResponse::warehouseCode))
                .toList();
    }

    // Retry outside the transaction so each attempt reads the latest stock and version.
    @Retryable(includes = OptimisticLockingFailureException.class, maxRetries = 2,
            delay = 25, multiplier = 2, jitter = 10)
    public InventoryResponse reserve(UUID key, @Valid StockRequest request) {
        return applyOnce(key, Operation.RESERVE, request);
    }

    public InventoryResponse release(UUID key, @Valid StockRequest request) {
        return applyOnce(key, Operation.RELEASE, request);
    }

    private InventoryResponse applyOnce(UUID key, Operation operation, StockRequest request) {
        if (!receipts.claim(key, operation, request)) {
            return receipts.findMatching(key, operation, request)
                    .orElseThrow(() -> new StockConflictException(
                            "Idempotency key already used for a different inventory request"));
        }

        InventoryResponse result = switch (operation) {
            case RECEIVE -> receiveStock(request);
            case RESERVE, RELEASE -> {
                Inventory stock = requireStock(request.productId(), request.warehouseCode());
                if (operation == Operation.RESERVE) {
                    stock.reserve(request.quantity());
                } else {
                    stock.release(request.quantity());
                }
                yield InventoryResponse.from(stock);
            }
        };
        receipts.complete(key, result);
        if (operation == Operation.RESERVE) {
            events.publishEvent(new StockReservedEvent(
                    result.productId(), result.warehouseCode(), request.quantity()));
        }
        return result;
    }

    private Inventory requireStock(UUID productId, String warehouseCode) {
        return inventory.findByProductIdAndWarehouseCodeIgnoreCase(productId, warehouseCode.strip())
                .orElseThrow(InventoryNotFoundException::new);
    }
}

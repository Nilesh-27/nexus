package com.nexus.api.inventory;

import com.nexus.api.inventory.dto.InventoryResponse;
import com.nexus.api.inventory.dto.StockRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
public class InventoryReceipts {
    public enum Operation { RECEIVE, RESERVE, RELEASE }

    private final JdbcTemplate jdbc;

    public InventoryReceipts(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // PostgreSQL waits for a competing insert to commit or roll back before deciding who owns the key.
    public boolean claim(UUID key, Operation operation, StockRequest request) {
        return jdbc.update("""
                INSERT INTO inventory_receipts (idempotency_key, operation_type, product_id, warehouse_code, quantity)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (idempotency_key) DO NOTHING
                """, key, operation.name(), request.productId(), code(request), request.quantity()) == 1;
    }

    public void complete(UUID key, InventoryResponse result) {
        int updated = jdbc.update("""
                UPDATE inventory_receipts SET on_hand = ?, reserved = ?
                WHERE idempotency_key = ? AND reserved IS NULL
                """, result.onHand(), result.reserved(), key);
        if (updated != 1) {
            throw new IllegalStateException("Inventory receipt could not be completed");
        }
    }

    public Optional<InventoryResponse> findMatching(UUID key, Operation operation, StockRequest request) {
        return jdbc.query("""
                SELECT product_id, warehouse_code, on_hand, reserved
                FROM inventory_receipts
                WHERE idempotency_key = ? AND operation_type = ? AND product_id = ?
                  AND warehouse_code = ? AND quantity = ?
                """, (row, index) -> {
            long onHand = row.getLong("on_hand");
            long reserved = row.getLong("reserved");
            return new InventoryResponse(row.getObject("product_id", UUID.class),
                    row.getString("warehouse_code"), onHand, reserved, onHand - reserved);
        }, key, operation.name(), request.productId(), code(request), request.quantity()).stream().findFirst();
    }

    // A single atomic statement lets multiple application instances clean disjoint batches.
    public int deleteExpiredBatch(int batchSize) {
        return jdbc.update("""
                DELETE FROM inventory_receipts
                WHERE idempotency_key IN (
                    SELECT idempotency_key FROM inventory_receipts
                    WHERE expires_at <= CURRENT_TIMESTAMP AND reserved IS NOT NULL
                    ORDER BY expires_at, idempotency_key
                    LIMIT ? FOR UPDATE SKIP LOCKED
                )
                """, batchSize);
    }

    private static String code(StockRequest request) {
        return request.warehouseCode().strip().toUpperCase(Locale.ROOT);
    }
}

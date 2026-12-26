package com.nexus.api.inventory;

import com.nexus.api.inventory.dto.StockRequest;
import com.nexus.api.product.domain.Product;
import com.nexus.api.product.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "inventory.receipts.cleanup-cron=-",
        "inventory.receipts.cleanup-batch-size=2"
})
@Transactional
class InventoryReceiptCleanupTest {
    @Autowired InventoryReceiptCleanup cleanup;
    @Autowired InventoryService service;
    @Autowired InventoryReceipts receipts;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;

    @Test
    void deletesAtExpiryWithoutChangingStockAndAllowsKeyReuse() {
        UUID id = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
        var request = new StockRequest(id, "BER", 100);
        UUID key = UUID.randomUUID();
        service.receive(key, request);
        assertEquals(604800L, jdbc.queryForObject("""
                SELECT EXTRACT(EPOCH FROM expires_at - created_at)::bigint
                FROM inventory_receipts WHERE idempotency_key = ?
                """, Long.class, key));

        cleanup.cleanUp();
        assertEquals(100, service.receive(key, request).onHand());

        // PostgreSQL CURRENT_TIMESTAMP stays fixed throughout this test transaction.
        expire(key);
        cleanup.cleanUp();
        assertEquals(100, service.availability(id, "BER").onHand());
        assertEquals(200, service.receive(key, request).onHand());
    }

    @Test
    void deletesOneThousandThenTheRemainder() {
        seedExpiredReceipts(1001);
        assertEquals(1000, receipts.deleteExpiredBatch(1000));
        assertEquals(1, receipts.deleteExpiredBatch(1000));
        assertEquals(0, receipts.deleteExpiredBatch(1000));
    }

    @Test
    void cleanupUsesConfiguredBatchSize() {
        seedExpiredReceipts(3);
        cleanup.cleanUp();
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM inventory_receipts", Integer.class));
        cleanup.cleanUp();
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM inventory_receipts", Integer.class));
    }

    private void seedExpiredReceipts(int count) {
        // Shadow the real table for this transaction to isolate the batch counts.
        jdbc.execute("""
                CREATE TEMP TABLE inventory_receipts
                (LIKE public.inventory_receipts INCLUDING ALL) ON COMMIT DROP
                """);
        jdbc.update("""
                INSERT INTO inventory_receipts
                    (idempotency_key, operation_type, product_id, warehouse_code, quantity,
                     on_hand, reserved, created_at, expires_at)
                SELECT gen_random_uuid(), 'RECEIVE', gen_random_uuid(), 'BER', 1,
                       1, 0, CURRENT_TIMESTAMP - INTERVAL '8 days', CURRENT_TIMESTAMP - INTERVAL '1 day'
                FROM generate_series(1, ?)
                """, count);
    }

    @Test
    void leavesUnfinishedClaimsAlone() {
        UUID key = UUID.randomUUID();
        var request = new StockRequest(UUID.randomUUID(), "BER", 1);
        assertTrue(receipts.claim(key, InventoryReceipts.Operation.RECEIVE, request));
        expire(key);
        cleanup.cleanUp();
        assertFalse(receipts.claim(key, InventoryReceipts.Operation.RECEIVE, request));
    }

    private void expire(UUID key) {
        assertEquals(1, jdbc.update("""
                UPDATE inventory_receipts SET created_at = CURRENT_TIMESTAMP - INTERVAL '168 hours',
                    expires_at = CURRENT_TIMESTAMP WHERE idempotency_key = ?
                """, key));
    }
}

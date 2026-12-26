package com.nexus.api.inventory;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(OutputCaptureExtension.class)
class InventoryCleanupMetricsTest {
    @Test
    void reportsFailuresAndRecoveryEvenWhenNothingExpires(CapturedOutput output) {
        var receipts = mock(InventoryReceipts.class);
        var failure = new DataAccessResourceFailureException("Simulated outage");
        when(receipts.deleteExpiredBatch(1000)).thenThrow(failure).thenReturn(0, 7);
        var registry = new SimpleMeterRegistry();
        try {
            var cleanup = new InventoryReceiptCleanup(receipts, registry, 1000);
            var last = registry.get("inventory.receipts.cleanup.last.success.seconds").gauge();
            var streak = registry.get("inventory.receipts.cleanup.consecutive.failures").gauge();
            assertThrows(DataAccessResourceFailureException.class, cleanup::cleanUp);
            assertEquals(0, last.value());
            assertEquals(1, streak.value());
            assertTrue(output.getAll().contains("cleanup failed consecutiveFailures=1"));

            cleanup.cleanUp();
            assertTrue(last.value() > 0);
            assertEquals(0, streak.value());
            cleanup.cleanUp();
            assertEquals(1, registry.get("inventory.receipts.cleanup.failures").counter().count());
            assertEquals(7, registry.get("inventory.receipts.cleanup.deleted").counter().count());
            assertEquals(3, registry.get("inventory.receipts.cleanup.duration").timer().count());
            assertTrue(output.getAll().contains("cleanup completed deleted=7"));
        } finally {
            registry.close();
        }
    }
}

package com.nexus.api.inventory;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class InventoryReceiptCleanup {
    private static final Logger log = LoggerFactory.getLogger(InventoryReceiptCleanup.class);
    private static final String PREFIX = "inventory.receipts.cleanup.";
    private final InventoryReceipts receipts;
    private final int batchSize;
    private final Counter deleted;
    private final Counter failures;
    private final Timer duration;
    private final AtomicLong lastSuccess = new AtomicLong();
    private final AtomicLong consecutiveFailures = new AtomicLong();

    public InventoryReceiptCleanup(InventoryReceipts receipts, MeterRegistry registry,
                                   @Value("${inventory.receipts.cleanup-batch-size}") int batchSize) {
        if (batchSize < 1) {
            throw new IllegalArgumentException("Cleanup batch size must be positive");
        }
        this.receipts = receipts;
        this.batchSize = batchSize;
        deleted = registry.counter(PREFIX + "deleted");
        failures = registry.counter(PREFIX + "failures");
        duration = registry.timer(PREFIX + "duration");
        registry.gauge(PREFIX + "last.success.seconds", lastSuccess);
        registry.gauge(PREFIX + "consecutive.failures", consecutiveFailures);
    }

    @Scheduled(cron = "${inventory.receipts.cleanup-cron}", zone = "UTC")
    public void cleanUp() {
        long started = System.nanoTime();
        try {
            int rows = receipts.deleteExpiredBatch(batchSize);
            deleted.increment(rows);
            consecutiveFailures.set(0);
            // An empty batch is still proof that the scheduler and database are working.
            lastSuccess.set(Instant.now().getEpochSecond());
            log.info("Inventory receipt cleanup completed deleted={} batchSize={} elapsedMs={}",
                    rows, batchSize, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        } catch (RuntimeException ex) {
            failures.increment();
            log.error("Inventory receipt cleanup failed consecutiveFailures={} batchSize={}",
                    consecutiveFailures.incrementAndGet(), batchSize, ex);
            throw ex;
        } finally {
            duration.record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
        }
    }
}

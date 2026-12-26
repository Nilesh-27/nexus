package com.nexus.api.inventory.event;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReservationMetricsTest {
    @Test
    void countsThreeReservationsAndThirtyFiveUnits() {
        var registry = new SimpleMeterRegistry();
        try {
            var metrics = new ReservationMetrics(registry);
            UUID productId = UUID.randomUUID();

            metrics.onStockReserved(new StockReservedEvent(productId, "BER", 5));
            metrics.onStockReserved(new StockReservedEvent(productId, "BER", 10));
            metrics.onStockReserved(new StockReservedEvent(productId, "MUC", 20));

            assertEquals(3, registry.get("inventory.reservations.success").counter().count());
            assertEquals(35, registry.get("inventory.reservations.units").counter().count());
        } finally {
            registry.close();
        }
    }
}

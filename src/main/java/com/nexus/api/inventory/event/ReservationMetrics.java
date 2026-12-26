package com.nexus.api.inventory.event;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class ReservationMetrics {
    private final Counter successfulReservations;
    private final Counter reservedUnits;

    public ReservationMetrics(MeterRegistry registry) {
        successfulReservations = Counter.builder("inventory.reservations.success")
                .description("Number of committed stock reservations, regardless of quantity")
                .register(registry);
        reservedUnits = Counter.builder("inventory.reservations.units")
                .description("Total number of units successfully reserved")
                .register(registry);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStockReserved(StockReservedEvent event) {
        successfulReservations.increment();
        reservedUnits.increment(event.quantity());
    }
}

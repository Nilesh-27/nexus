package com.nexus.api.inventory;

import com.nexus.api.inventory.dto.InventoryResponse;
import com.nexus.api.inventory.dto.StockRequest;
import com.nexus.api.product.domain.Product;
import com.nexus.api.product.repository.ProductRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.ConfigurableTransactionManager;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class InventoryConcurrencyTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryService service;
    @Autowired InventoryRepository inventory;
    @Autowired ProductRepository products;
    @Autowired TransactionTemplate transactions;

    @Autowired ConfigurableTransactionManager manager;
    @Autowired MeterRegistry registry;

    private double reservedUnits() {
        return registry.get("inventory.reservations.units").counter().count();
    }

    private double successfulReservations() {
        return registry.get("inventory.reservations.success").counter().count();
    }

    @Test
    void countsOneCommittedReservationEvenWhenReplayed() {
        UUID id = products.saveAndFlush(new Product("EVENT-" + UUID.randomUUID(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
        try {
            double before = successfulReservations();
            double unitsBefore = reservedUnits();
            UUID key = UUID.randomUUID();
            var request = new StockRequest(id, "BER", 4);
            service.receive(UUID.randomUUID(), request);
            transactions.executeWithoutResult(status -> {
                service.reserve(key, request);
                assertEquals(before, successfulReservations(), "Still waiting for commit");
                assertEquals(unitsBefore, reservedUnits());
            });
            assertEquals(before + 1, successfulReservations());
            assertEquals(unitsBefore + 4, reservedUnits());
            service.reserve(key, request);
            service.release(UUID.randomUUID(), request);
            assertEquals(before + 1, successfulReservations(), "Replay and release must not count");
            assertEquals(unitsBefore + 4, reservedUnits(), "Replay and release must not change units");
        } finally {
            deleteFixture(id);
        }
    }

    @Test
    void ignoresPublishedEventWhenReservationRollsBack() {
        UUID id = products.saveAndFlush(new Product("EVENT-" + UUID.randomUUID(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
        try {
            var request = new StockRequest(id, "BER", 4);
            service.receive(UUID.randomUUID(), request);
            double before = successfulReservations();
            double unitsBefore = reservedUnits();
            transactions.executeWithoutResult(status -> {
                service.reserve(UUID.randomUUID(), request);
                status.setRollbackOnly();
            });
            assertEquals(before, successfulReservations());
            assertEquals(unitsBefore, reservedUnits(), "Rolled-back units must not count");
            assertEquals(4, service.availability(id, "BER").available());
        } finally {
            deleteFixture(id);
        }
    }

    @Test
    void retriesTheStaleReservationAgainstTheRemainingSixUnits() throws Exception {
        raceWithRetries(10, 4, List.of(4L, 8L), 2);
    }

    @Test
    void retryRejectsInsufficientStockWithoutRetryingTheBusinessError() throws Exception {
        raceWithRetries(5, 5, List.of(0L, 5L), 0);
    }

    private void raceWithRetries(long initial, long quantity, List<Long> expectedReserved,
                                 long expectedAvailable) throws Exception {
        UUID id = products.saveAndFlush(new Product("RACE-" + UUID.randomUUID(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
        var request = new StockRequest(id, "BER", quantity);
        var attempts = new AtomicInteger();
        var barrier = new CyclicBarrier(2);
        // Hold only the first two commits. The retry has no partner to wait for.
        var listener = new TransactionExecutionListener() {
            @Override
            public void beforeBegin(TransactionExecution tx) {
                if (isReservation(tx)) {
                    attempts.incrementAndGet();
                }
            }

            @Override
            public void beforeCommit(TransactionExecution tx) {
                if (isReservation(tx) && attempts.get() <= 2) {
                    awaitBothCustomers(barrier);
                }
            }

            private boolean isReservation(TransactionExecution tx) {
                return tx.getTransactionName().equals(InventoryService.class.getName() + ".reserve");
            }
        };
        try {
            service.receive(UUID.randomUUID(), new StockRequest(id, "BER", initial));
            double before = successfulReservations();
            double unitsBefore = reservedUnits();
            manager.addListener(listener);
            try (var workers = Executors.newFixedThreadPool(2)) {
                var alice = workers.submit(() -> reservedAfterCommit(request));
                var bob = workers.submit(() -> reservedAfterCommit(request));
                var results = List.of(alice.get(20, TimeUnit.SECONDS), bob.get(20, TimeUnit.SECONDS));
                assertEquals(expectedReserved, results.stream().sorted().toList());
                assertEquals(3, attempts.get(), "Two original transactions and one retry");
            }

            var balance = service.availability(id, "BER");
            long committed = expectedReserved.stream().filter(value -> value > 0).count();
            assertEquals(before + committed, successfulReservations(), "Failed attempts must not count");
            assertEquals(unitsBefore + committed * quantity, reservedUnits(), "Only committed units count");
            assertEquals(initial, balance.onHand());
            assertEquals(initial - expectedAvailable, balance.reserved());
            assertEquals(expectedAvailable, balance.available());
        } finally {
            manager.getTransactionExecutionListeners().remove(listener);
            deleteFixture(id);
        }
    }

    private long reservedAfterCommit(StockRequest request) {
        try {
            return service.reserve(UUID.randomUUID(), request).reserved();
        } catch (StockConflictException insufficient) {
            assertEquals("Insufficient available stock", insufficient.getMessage());
            return 0L;
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(InventoryReceipts.Operation.class)
    void simultaneousDuplicatesApplyOnce(InventoryReceipts.Operation operation) throws Exception {
        UUID id = products.saveAndFlush(new Product("RACE-" + UUID.randomUUID(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
        UUID key = UUID.randomUUID();
        try {
            var request = new StockRequest(id, "BER", 100);
            if (operation != InventoryReceipts.Operation.RECEIVE) {
                service.receive(UUID.randomUUID(), new StockRequest(id, "BER", 200));
            }
            if (operation == InventoryReceipts.Operation.RELEASE) {
                service.reserve(UUID.randomUUID(), new StockRequest(id, "BER", 200));
            }
            var start = new CyclicBarrier(2);
            try (var workers = Executors.newFixedThreadPool(2)) {
                // Both transactions must start before either tries to insert the key.
                java.util.concurrent.Callable<InventoryResponse> attempt = () ->
                        transactions.execute(status -> {
                            awaitBothCustomers(start);
                            return switch (operation) {
                                case RECEIVE -> service.receive(key, request);
                                case RESERVE -> service.reserve(key, request);
                                case RELEASE -> service.release(key, request);
                            };
                        });
                var first = workers.submit(attempt);
                var second = workers.submit(attempt);
                var receipt = first.get(20, TimeUnit.SECONDS);
                assertEquals(receipt, second.get(20, TimeUnit.SECONDS));
                assertEquals(100, receipt.available());
            }
            assertEquals(100, service.availability(id, "BER").available());
        } finally {
            deleteFixture(id);
        }
    }

    @Test
    void failedReservationRollsBackItsKey() {
        UUID id = products.saveAndFlush(new Product("RACE-" + UUID.randomUUID(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
        try {
            UUID key = UUID.randomUUID();
            var request = new StockRequest(id, "BER", 5);
            service.receive(UUID.randomUUID(), new StockRequest(id, "BER", 3));
            assertThrows(StockConflictException.class, () -> service.reserve(key, request));
            service.receive(UUID.randomUUID(), new StockRequest(id, "BER", 2));
            assertEquals(5, service.reserve(key, request).reserved());
            assertEquals(0, service.availability(id, "BER").available());
        } finally {
            deleteFixture(id);
        }
    }

    private enum Outcome { COMMITTED, VERSION_CONFLICT }

    @Test
    void onlyOneCustomerCanReserveTheLastFiveUnits() throws Exception {
        // Commit setup so both customer transactions can see the same five units.
        UUID id = products.saveAndFlush(new Product("RACE-" + UUID.randomUUID(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
        var request = new StockRequest(id, "BER", 5);
        try {
            assertEquals(5, service.receive(UUID.randomUUID(), request).available());
            var readyToCommit = new CyclicBarrier(2);
            try (var workers = Executors.newFixedThreadPool(2)) {
                var alice = workers.submit(() -> reserveFive(request, readyToCommit));
                var bob = workers.submit(() -> reserveFive(request, readyToCommit));

                var outcomes = List.of(alice.get(20, TimeUnit.SECONDS), bob.get(20, TimeUnit.SECONDS));
                assertTrue(outcomes.contains(Outcome.COMMITTED), outcomes::toString);
                assertTrue(outcomes.contains(Outcome.VERSION_CONFLICT), outcomes::toString);
            }

            // Read in a fresh transaction after both attempts have finished.
            var balance = service.availability(id, "BER");
            assertEquals(5, balance.onHand());
            assertEquals(5, balance.reserved());
            assertEquals(0, balance.available());
            assertThrows(StockConflictException.class, () -> service.reserve(UUID.randomUUID(), request));
        } finally {
            deleteFixture(id);
        }
    }

    private void deleteFixture(UUID id) {
        transactions.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM inventory_receipts WHERE product_id = ?", id);
            inventory.findByProductIdAndWarehouseCodeIgnoreCase(id, "BER").ifPresent(inventory::delete);
            inventory.flush();
            products.deleteById(id);
        });
    }

    private Outcome reserveFive(StockRequest request, CyclicBarrier readyToCommit) {
        try {
            transactions.executeWithoutResult(status -> {
                // reserve joins this thread's transaction. Neither worker can commit yet.
                var pending = service.reserve(UUID.randomUUID(), request);
                assertEquals(5, pending.reserved());
                assertEquals(0, pending.available());
                awaitBothCustomers(readyToCommit);
            });
            // Only count success after Hibernate flushes and the transaction commits.
            return Outcome.COMMITTED;
        } catch (OptimisticLockingFailureException staleVersion) {
            return Outcome.VERSION_CONFLICT;
        }
    }

    private static void awaitBothCustomers(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Reservation interrupted", ex);
        } catch (BrokenBarrierException | TimeoutException ex) {
            throw new AssertionError("Both customers must reach the commit point", ex);
        }
    }
}

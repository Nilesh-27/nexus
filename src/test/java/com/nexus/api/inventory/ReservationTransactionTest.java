package com.nexus.api.inventory;

import com.nexus.api.audit.CheckoutAuditService;
import com.nexus.api.inventory.dto.StockRequest;
import com.nexus.api.product.domain.Product;
import com.nexus.api.product.repository.ProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import({ReservationTransactionTest.Checkout.class, ReservationTransactionTest.SharedAudit.class})
// No test-level transaction: the checkout proxy must actually commit or roll back.
class ReservationTransactionTest {
    @Autowired Checkout checkout;
    @Autowired JdbcTemplate jdbc;
    private final UUID attemptId = UUID.randomUUID();
    @Autowired InventoryRepository inventory;
    @Autowired ProductRepository products;
    @Autowired TransactionTemplate transactions;

    private record Cart(UUID laptop, UUID mouse, UUID keyboard) {}
    private Cart cart;

    @BeforeEach
    void seedStock() {
        cart = transactions.execute(status -> new Cart(
                seed("Laptop", 5), seed("Mouse", 10), seed("Keyboard", 1)));
    }

    private UUID seed(String name, long units) {
        Product product = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                name, null, BigDecimal.TEN, "EUR"));
        Inventory stock = new Inventory(product.getId(), "BER");
        stock.receive(units);
        inventory.save(stock);
        return product.getId();
    }

    @Test
    void catchingLocalFailureCommitsEarlierReservations() {
        assertFalse(checkout.reserve(cart, FailureHandling.CATCH_LOCAL));
        assertAvailable(4, 8, 1);
    }

    @Test
    void rethrowingLocalFailureRollsBackEarlierReservations() {
        assertThrows(StockConflictException.class,
                () -> checkout.reserve(cart, FailureHandling.RETHROW_LOCAL));
        assertAvailable(5, 10, 1);
    }

    @Test
    void catchingFailureFromTransactionalServiceCannotUndoRollbackOnly() {
        assertThrows(UnexpectedRollbackException.class,
                () -> checkout.reserve(cart, FailureHandling.CATCH_SERVICE));
        assertAvailable(5, 10, 1);
    }

    @Test
    void requiredAuditRollsBackWithCheckout() {
        var failure = assertThrows(StockConflictException.class,
                () -> checkout.reserveWithAudit(cart, attemptId, false));
        assertEquals("Insufficient available stock", failure.getMessage());
        assertAvailable(5, 10, 1);
        assertEquals(List.of(), auditReasons());
    }

    @Test
    void requiresNewAuditSurvivesCheckoutRollback() {
        var failure = assertThrows(StockConflictException.class,
                () -> checkout.reserveWithAudit(cart, attemptId, true));
        assertEquals("Insufficient available stock", failure.getMessage());
        assertAvailable(5, 10, 1);
        assertEquals(List.of(failure.getMessage()), auditReasons());
    }

    private List<String> auditReasons() {
        return jdbc.queryForList("SELECT reason FROM checkout_failure_audit WHERE attempt_id = ?",
                String.class, attemptId);
    }

    private void assertAvailable(long laptops, long mice, long keyboards) {
        transactions.executeWithoutResult(status -> {
            assertEquals(laptops, stock(cart.laptop()).available(), "Laptop");
            assertEquals(mice, stock(cart.mouse()).available(), "Mouse");
            assertEquals(keyboards, stock(cart.keyboard()).available(), "Keyboard");
        });
    }

    private Inventory stock(UUID id) {
        return inventory.findByProductIdAndWarehouseCodeIgnoreCase(id, "BER").orElseThrow();
    }

    @AfterEach
    void removeTestProducts() {
        if (cart == null) return;
        transactions.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM checkout_failure_audit WHERE attempt_id = ?", attemptId);
            var ids = List.of(cart.laptop(), cart.mouse(), cart.keyboard());
            for (UUID id : ids) {
                inventory.delete(stock(id));
            }
            inventory.flush();
            products.deleteAllById(ids);
        });
    }

    enum FailureHandling { CATCH_LOCAL, RETHROW_LOCAL, CATCH_SERVICE }

    // Control case: the same write participates in the checkout transaction.
    static class SharedAudit {
        private final JdbcTemplate jdbc;

        SharedAudit(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Transactional(propagation = Propagation.REQUIRED)
        public void saveFailure(UUID attemptId, String reason) {
            jdbc.update("INSERT INTO checkout_failure_audit (attempt_id, reason) VALUES (?, ?)",
                    attemptId, reason);
        }
    }

    // Test-only stand-in for the future order service.
    static class Checkout {
        private final InventoryRepository inventory;
        private final InventoryService service;

        private final CheckoutAuditService audit;
        private final SharedAudit sharedAudit;

        Checkout(InventoryRepository inventory, InventoryService service,
                 CheckoutAuditService audit, SharedAudit sharedAudit) {
            this.audit = audit;
            this.sharedAudit = sharedAudit;
            this.inventory = inventory;
            this.service = service;
        }

        @Transactional
        public void reserveWithAudit(Cart cart, UUID attemptId, boolean independentAudit) {
            try {
                service.reserve(UUID.randomUUID(), new StockRequest(cart.laptop(), "BER", 1));
                service.reserve(UUID.randomUUID(), new StockRequest(cart.mouse(), "BER", 2));
                inventory.flush();
                service.reserve(UUID.randomUUID(), new StockRequest(cart.keyboard(), "BER", 3));
            } catch (StockConflictException ex) {
                if (independentAudit) {
                    audit.saveFailure(attemptId, ex.getMessage());
                } else {
                    sharedAudit.saveFailure(attemptId, ex.getMessage());
                }
                throw ex;
            }
        }

        @Transactional
        public boolean reserve(Cart cart, FailureHandling handling) {
            reserveLocally(cart.laptop(), 1);
            reserveLocally(cart.mouse(), 2);
            inventory.flush(); // Send both updates to PostgreSQL without committing them.
            try {
                if (handling == FailureHandling.CATCH_SERVICE) {
                    service.reserve(UUID.randomUUID(), new StockRequest(cart.keyboard(), "BER", 3));
                } else {
                    reserveLocally(cart.keyboard(), 3);
                }
                return true;
            } catch (StockConflictException ex) {
                if (handling == FailureHandling.RETHROW_LOCAL) {
                    throw ex;
                }
                return false;
            }
        }

        private void reserveLocally(UUID id, long units) {
            Inventory stock = inventory.findByProductIdAndWarehouseCodeIgnoreCase(id, "BER").orElseThrow();
            stock.reserve(units);
        }
    }
}

package com.nexus.api.order;

import com.nexus.api.inventory.InventoryService;
import com.nexus.api.inventory.StockConflictException;
import com.nexus.api.inventory.dto.StockRequest;
import com.nexus.api.product.domain.Product;
import com.nexus.api.product.repository.ProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class OrderConfirmationTest {
    @Autowired OrderService orders;
    @Autowired ConfirmationOutbox outbox;
    @Autowired ConfirmationWorker worker;
    @Autowired InventoryService inventory;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    @MockitoBean JavaMailSenderImpl mail;

    private final String email = UUID.randomUUID() + "@example.test";
    private UUID productId;
    private StockRequest item;

    private UUID placeOrder(List<StockRequest> items) {
        return orders.placeOrder(email, items, "https://issuer.example", "customer-1");
    }

    @BeforeEach
    void seedStock() {
        var factory = new JavaMailSenderImpl();
        when(mail.createMimeMessage()).thenAnswer(call -> factory.createMimeMessage());
        productId = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
        inventory.receive(UUID.randomUUID(), new StockRequest(productId, "BER", 5));
        item = new StockRequest(productId, "BER", 2);
    }

    @Test
    void freshWorkerDeliversCommittedOrderOnlyOnce() throws Exception {
        UUID id = transactions.execute(status -> {
            UUID pending = placeOrder(List.of(item, item));
            verifyNoInteractions(mail);
            return pending;
        });

        verifyNoInteractions(mail);
        assertTrue(outbox.dueOrders().contains(id));
        var restarted = new ConfirmationWorker(new ConfirmationOutbox(jdbc), mail, "orders@nexus.example");
        restarted.deliver(id);
        restarted.deliver(id);
        assertTrue(sent(id));
        var sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mail).send(sent.capture());
        verify(mail).createMimeMessage();
        verifyNoMoreInteractions(mail);
        assertEquals(email, sent.getValue().getAllRecipients()[0].toString());
        assertTrue(sent.getValue().getContent().toString().contains(id.toString()));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM order_items WHERE order_id = ?", Integer.class, id));
        assertEquals(1, inventory.availability(productId, "BER").available());
    }

    @Test
    void providerDeduplicatesAfterAcceptanceBeforeAcknowledgement() {
        UUID id = placeOrder(List.of(item));
        // Simulate a provider that accepts each key once and replays success on retry.
        var inbox = new java.util.HashMap<String, String>();
        doAnswer(call -> {
            MimeMessage message = call.getArgument(0);
            message.saveChanges();
            String key = message.getHeader("Resend-Idempotency-Key", null);
            String body = message.getContent().toString();
            String previous = inbox.putIfAbsent(key, body);
            if (previous != null) assertEquals(previous, body);
            return null;
        }).when(mail).send(any(MimeMessage.class));

        var interrupted = spy(new ConfirmationOutbox(jdbc));
        doThrow(new IllegalStateException("Crash before sent_at"))
                .when(interrupted).markSent(eq(id), any(UUID.class));
        var firstWorker = new ConfirmationWorker(interrupted, mail, "orders@nexus.example");
        assertThrows(IllegalStateException.class, () -> firstWorker.deliver(id));
        assertFalse(sent(id));
        assertTrue(inbox.containsKey("order-confirmation/" + id));

        makeDue(id);
        worker.deliver(id);
        verify(mail, times(2)).send(any(MimeMessage.class));
        assertEquals(1, inbox.size());
        assertTrue(sent(id));

        UUID another = placeOrder(List.of(item));
        worker.deliver(another);
        assertTrue(inbox.containsKey("order-confirmation/" + another));
        assertEquals(2, inbox.size());
    }

    @Test
    void explicitRollbackDiscardsTheEvent() {
        transactions.executeWithoutResult(status -> {
            placeOrder(List.of(item));
            status.setRollbackOnly();
        });
        assertNothingCommitted();
    }

    @Test
    void failureOnTheSecondLineRollsBackTheFirst() {
        var tooMany = new StockRequest(productId, "BER", 4);
        assertThrows(StockConflictException.class, () -> placeOrder(List.of(item, tooMany)));
        assertNothingCommitted();
    }

    @Test
    void databaseRejectingCommitAfterEnqueueSuppressesEmail() {
        RuntimeException failure = assertThrows(RuntimeException.class, () ->
                transactions.executeWithoutResult(status -> {
                    // PostgreSQL will detect this duplicate only at COMMIT.
                    jdbc.execute("""
                            CREATE TEMP TABLE commit_probe (
                                id INT UNIQUE DEFERRABLE INITIALLY DEFERRED
                            ) ON COMMIT DROP
                            """);
                    jdbc.update("INSERT INTO commit_probe VALUES (1), (1)");
                    assertNotNull(placeOrder(List.of(item)));
                    verifyNoInteractions(mail);
                }));
        Throwable cause = failure;
        while (cause.getCause() != null) cause = cause.getCause();
        assertEquals("23505", assertInstanceOf(SQLException.class, cause).getSQLState());
        assertNothingCommitted();
    }

    @Test
    void retriesMailFailureWithoutRepeatingCheckout() {
        doThrow(new MailSendException("Simulated outage")).doNothing()
                .when(mail).send(any(MimeMessage.class));
        UUID id = placeOrder(List.of(item));
        worker.deliver(id);
        assertFalse(sent(id));
        assertFalse(outbox.dueOrders().contains(id));
        worker.deliver(id);
        verify(mail, times(1)).send(any(MimeMessage.class));

        makeDue(id);
        worker.deliver(id);
        verify(mail, times(2)).send(any(MimeMessage.class));
        assertTrue(sent(id));
        assertEquals(3, inventory.availability(productId, "BER").available());
    }

    @Test
    void recoversAbandonedClaimAndRejectsStaleAcknowledgement() {
        UUID id = placeOrder(List.of(item));
        UUID oldToken = UUID.randomUUID();
        assertTrue(outbox.claim(id, oldToken).isPresent());
        worker.deliver(id);
        verifyNoInteractions(mail);

        makeDue(id);
        UUID replacement = UUID.randomUUID();
        assertTrue(outbox.claim(id, replacement).isPresent());
        assertFalse(outbox.markSent(id, oldToken));
        assertFalse(outbox.markFailed(id, oldToken, "MailSendException"));
        assertTrue(outbox.markFailed(id, replacement, "MailSendException"));
        makeDue(id);
        worker.deliver(id);
        verify(mail).send(any(MimeMessage.class));
        assertTrue(sent(id));
    }

    @Test
    void competingWorkersOnlySendOnce() throws Exception {
        UUID id = placeOrder(List.of(item));
        var start = new CyclicBarrier(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Void> deliver = () -> {
                start.await(5, TimeUnit.SECONDS);
                worker.deliver(id);
                return null;
            };
            var first = workers.submit(deliver);
            var second = workers.submit(deliver);
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        verify(mail).send(any(MimeMessage.class));
        assertTrue(sent(id));
    }

    @Test
    void stopsAfterFiveFailuresEvenWhenDue() {
        doThrow(new MailSendException("Offline")).when(mail).send(any(MimeMessage.class));
        UUID id = placeOrder(List.of(item));
        for (int attempt = 0; attempt < 6; attempt++) {
            makeDue(id);
            worker.deliver(id);
        }
        verify(mail, times(5)).send(any(MimeMessage.class));
        assertTrue(jdbc.queryForObject("""
                SELECT failed_at IS NOT NULL AND failures = 5 AND sent_at IS NULL
                FROM order_confirmation_outbox WHERE order_id = ?
                """, Boolean.class, id));
        assertFalse(outbox.dueOrders().contains(id));
    }

    private boolean sent(UUID id) {
        return jdbc.queryForObject("SELECT sent_at IS NOT NULL FROM order_confirmation_outbox WHERE order_id = ?",
                Boolean.class, id);
    }

    private void makeDue(UUID id) {
        jdbc.update("UPDATE order_confirmation_outbox SET available_at = CURRENT_TIMESTAMP WHERE order_id = ?", id);
    }

    private void assertNothingCommitted() {
        verifyNoInteractions(mail);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM order_confirmation_outbox WHERE recipient = ?",
                Integer.class, email));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM orders WHERE customer_email = ?", Integer.class, email));
        assertEquals(5, inventory.availability(productId, "BER").available());
    }

    @AfterEach
    void cleanUp() {
        transactions.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM orders WHERE customer_email = ?", email);
            jdbc.update("DELETE FROM inventory_receipts WHERE product_id = ?", productId);
            jdbc.update("DELETE FROM inventory WHERE product_id = ?", productId);
            products.deleteById(productId);
        });
    }
}

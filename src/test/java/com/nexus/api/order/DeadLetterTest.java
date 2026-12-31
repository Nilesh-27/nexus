package com.nexus.api.order;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class DeadLetterTest {
    private static final String BASE = "/api/v1/admin/dead-letters";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ConfirmationWorker worker;
    @Autowired DeadLetterService service;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean JavaMailSenderImpl mail;
    private final UUID id = UUID.randomUUID();
    private Instant failedAt;

    @BeforeEach
    void seed() {
        when(decoder.decode("admin")).thenReturn(token("nexus.admin"));
        when(decoder.decode("reader")).thenReturn(token("read"));
        jdbc.update("INSERT INTO orders (id, customer_email) VALUES (?, 'test@example.test')", id);
        failedAt = jdbc.queryForObject("""
                INSERT INTO order_confirmation_outbox
                    (order_id, recipient, failures, failed_at, failure_type)
                VALUES (?, 'test@example.test', 5, CURRENT_TIMESTAMP, 'MailSendException')
                RETURNING failed_at
                """, (rs, i) -> rs.getTimestamp(1).toInstant(), id);
    }

    private Jwt token(String scope) {
        return Jwt.withTokenValue("fixture").header("alg", "RS256")
                .issuer("https://issuer.example").expiresAt(Instant.now().plusSeconds(120)).subject("operator-7").claim("scope", scope).build();
    }

    private ResultActions retry(String token, Instant timestamp, boolean accept) throws Exception {
        return mvc.perform(post(BASE + "/" + id + "/retry").header("Authorization", "Bearer " + token)
                .contentType("application/json").content("""
                    {"failedAt":"%s","acceptDuplicateRisk":%s}
                    """.formatted(timestamp, accept)));
    }

    @Test
    void protectsInspectionAndRecovery() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE).header("Authorization", "Bearer reader")).andExpect(status().isForbidden());
        retry("reader", failedAt, true).andExpect(status().isForbidden());
        assertEquals(0, auditCount());
    }

    @Test
    void requeuesOnceAndLeavesDeliveryToWorker() throws Exception {
        mvc.perform(get(BASE).header("Authorization", "Bearer admin")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(id.toString())))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("test@example.test"))));
        retry("admin", failedAt.minusSeconds(1), false).andExpect(status().isConflict());
        retry("admin", failedAt, false).andExpect(status().isAccepted());
        retry("admin", failedAt, false).andExpect(status().isConflict());
        assertEquals(1, auditCount());
        assertEquals("operator-7", jdbc.queryForObject(
                "SELECT requested_by FROM confirmation_recovery_audit WHERE order_id = ?", String.class, id));
        verifyNoInteractions(mail);
        when(mail.createMimeMessage()).thenReturn(new JavaMailSenderImpl().createMimeMessage());
        worker.deliver(id);
        worker.deliver(id);
        verify(mail).send(any(MimeMessage.class));
        assertTrue(jdbc.queryForObject("SELECT sent_at IS NOT NULL AND failures = 0 FROM order_confirmation_outbox WHERE order_id = ?", Boolean.class, id));
        retry("admin", failedAt, true).andExpect(status().isConflict());
    }

    @Test
    void olderMessagesNeedExplicitAcknowledgement() throws Exception {
        jdbc.update("UPDATE order_confirmation_outbox SET created_at = now() - interval '25 hours' WHERE order_id = ?", id);
        retry("admin", failedAt, false).andExpect(status().isConflict());
        assertEquals(0, auditCount());
        retry("admin", failedAt, true).andExpect(status().isAccepted());
        assertTrue(jdbc.queryForObject("SELECT duplicate_risk_accepted FROM confirmation_recovery_audit WHERE order_id = ?", Boolean.class, id));
    }

    @Test
    void concurrentRecoveryHasOneWinner() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> attempt = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return service.retry(id, failedAt, false, "operator-7");
            };
            var a = pool.submit(attempt);
            var b = pool.submit(attempt);
            assertNotEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            assertEquals(1, auditCount());
        }
    }

    private int auditCount() {
        return jdbc.queryForObject("SELECT count(*) FROM confirmation_recovery_audit WHERE order_id = ?", Integer.class, id);
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM confirmation_recovery_audit WHERE order_id = ?", id);
        jdbc.update("DELETE FROM orders WHERE id = ?", id);
    }
}

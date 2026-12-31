package com.nexus.api.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import jakarta.mail.MessagingException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class ConfirmationWorker {
    private static final Logger log = LoggerFactory.getLogger(ConfirmationWorker.class);
    private final ConfirmationOutbox outbox;
    private final JavaMailSender mail;
    private final String from;

    public ConfirmationWorker(ConfirmationOutbox outbox, JavaMailSender mail,
                              @Value("${nexus.mail.from}") String from) {
        this.outbox = outbox;
        this.mail = mail;
        this.from = from;
    }

    @Scheduled(cron = "${nexus.mail.outbox-cron}")
    public void poll() {
        outbox.dueOrders().forEach(this::deliver);
    }

    // Keep SMTP outside a database transaction. A crashed worker's lease expires automatically.
    void deliver(UUID id) {
        UUID token = UUID.randomUUID();
        outbox.claim(id, token).ifPresent(event -> {
            try {
                var message = mail.createMimeMessage();
                var helper = new MimeMessageHelper(message, "UTF-8");
                helper.setFrom(from);
                helper.setTo(event.customerEmail());
                helper.setSubject("Order confirmation " + id);
                helper.setText("Thank you for your order. Your order number is " + id + ".");
                // Claims change on retry. The logical confirmation must keep the same key.
                message.setHeader("Resend-Idempotency-Key", "order-confirmation/" + event.orderId());
                mail.send(message);
            } catch (MessagingException | MailException failure) {
                if (!outbox.markFailed(id, token, failure.getClass().getSimpleName())) {
                    log.warn("Lost confirmation claim for order {}", id);
                }
                log.error("Confirmation delivery failed for order {} ({})", id, failure.getClass().getSimpleName());
                return;
            }
            if (!outbox.markSent(id, token)) {
                log.warn("Confirmation sent after losing claim for order {}", id);
            }
        });
    }
}

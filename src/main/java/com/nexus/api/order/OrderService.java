package com.nexus.api.order;

import com.nexus.api.inventory.InventoryService;
import com.nexus.api.inventory.dto.StockRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.UUID;
import java.util.Optional;

@Service
@Validated
public class OrderService {
    private final JdbcTemplate jdbc;
    private final InventoryService inventory;
    private final ConfirmationOutbox outbox;

    public OrderService(JdbcTemplate jdbc, InventoryService inventory, ConfirmationOutbox outbox) {
        this.jdbc = jdbc;
        this.inventory = inventory;
        this.outbox = outbox;
    }

    public record OrderView(UUID orderId, List<StockRequest> items) {}

    @Transactional(readOnly = true)
    public Optional<OrderView> find(UUID id, String issuer, String subject, boolean support) {
        var items = jdbc.query("""
                SELECT i.product_id, i.warehouse_code, i.quantity
                FROM order_items i JOIN orders o ON o.id = i.order_id
                WHERE o.id = ? AND (? OR (o.customer_issuer = ? AND o.customer_subject = ?))
                ORDER BY i.line_number
                """, (rs, index) -> new StockRequest(rs.getObject("product_id", UUID.class),
                rs.getString("warehouse_code"), rs.getLong("quantity")), id, support, issuer, subject);
        return items.isEmpty() ? Optional.empty() : Optional.of(new OrderView(id, items));
    }

    @Transactional
    public UUID placeOrder(@NotBlank @Email @Size(max = 254) String email,
                           @NotEmpty List<@NotNull @Valid StockRequest> items,
                           @NotBlank String issuer, @NotBlank String subject) {
        UUID orderId = UUID.randomUUID();
        jdbc.update("INSERT INTO orders (id, customer_email, customer_issuer, customer_subject) VALUES (?, ?, ?, ?)",
                orderId, email, issuer, subject);
        int line = 0;
        for (StockRequest item : items) {
            var balance = inventory.reserve(UUID.randomUUID(), item);
            jdbc.update("""
                    INSERT INTO order_items (order_id, line_number, product_id, warehouse_code, quantity)
                    VALUES (?, ?, ?, ?, ?)
                    """, orderId, ++line, item.productId(), balance.warehouseCode(), item.quantity());
        }
        outbox.enqueue(new OrderPlacedEvent(orderId, email));
        return orderId;
    }
}

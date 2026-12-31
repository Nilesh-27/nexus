package com.nexus.api.order;

import com.nexus.api.inventory.dto.StockRequest;
import com.nexus.api.security.VerifiedEmail;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.HttpClientErrorException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {
    private final OrderService orders;

    private final VerifiedEmail verifiedEmail;

    public OrderController(OrderService orders, VerifiedEmail verifiedEmail) {
        this.verifiedEmail = verifiedEmail;
        this.orders = orders;
    }

    public record Checkout(@NotEmpty List<@NotNull @Valid StockRequest> items) {}

    @PostMapping
    public ResponseEntity<Void> create(@Valid @RequestBody Checkout request, JwtAuthenticationToken auth) {
        var jwt = auth.getToken();
        String email;
        try {
            email = verifiedEmail.resolve(jwt);
        } catch (HttpClientErrorException.Unauthorized ex) {
            return ResponseEntity.status(401).build();
        } catch (RestClientException ex) {
            return ResponseEntity.status(503).build();
        }
        if (email == null || email.isBlank()) {
            return ResponseEntity.status(403).build();
        }
        UUID id = orders.placeOrder(email, request.items(), jwt.getClaimAsString("iss"), jwt.getSubject());
        return ResponseEntity.created(URI.create("/api/v1/orders/" + id)).build();
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderService.OrderView> get(@PathVariable UUID id, JwtAuthenticationToken auth) {
        boolean support = auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_SUPPORT_AGENT"));
        var jwt = auth.getToken();
        return ResponseEntity.of(orders.find(id, jwt.getClaimAsString("iss"), jwt.getSubject(), support));
    }
}

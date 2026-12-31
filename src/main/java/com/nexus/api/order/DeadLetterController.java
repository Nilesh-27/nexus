package com.nexus.api.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/dead-letters")
public class DeadLetterController {
    private final DeadLetterService service;

    public DeadLetterController(DeadLetterService service) {
        this.service = service;
    }

    @GetMapping
    public List<DeadLetterService.Failure> list(@RequestParam(defaultValue = "0") @Min(0) int page) {
        return service.list(page);
    }

    public record RetryRequest(@NotNull Instant failedAt, boolean acceptDuplicateRisk) {}

    @PostMapping("/{orderId}/retry")
    public ResponseEntity<?> retry(@PathVariable UUID orderId, @Valid @RequestBody RetryRequest request,
                                   @AuthenticationPrincipal Jwt jwt) {
        if (jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (!service.retry(orderId, request.failedAt(), request.acceptDuplicateRisk(), jwt.getSubject())) {
            return ResponseEntity.of(ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                    "Refresh the queue and check the failure timestamp and duplicate risk.")).build();
        }
        return ResponseEntity.accepted().build();
    }
}

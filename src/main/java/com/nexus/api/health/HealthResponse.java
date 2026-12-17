package com.nexus.api.health;

public record HealthResponse(
        String application,
        String status
) {
}

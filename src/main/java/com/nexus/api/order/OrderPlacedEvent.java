package com.nexus.api.order;

import java.util.UUID;

public record OrderPlacedEvent(UUID orderId, String customerEmail) {}

package com.nexus.api.security;

import org.springframework.security.oauth2.jwt.Jwt;

@FunctionalInterface
public interface VerifiedEmail {
    String resolve(Jwt jwt);
}

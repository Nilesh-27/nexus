package com.nexus.api.security;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.util.*;

@Configuration(proxyBeanMethods = false)
public class ApiSecurity {
    private static final Set<String> ROLES = Set.of("ADMIN", "WAREHOUSE_MANAGER", "CUSTOMER", "SUPPORT_AGENT");

    @Bean
    @org.springframework.context.annotation.Profile("!cognito")
    VerifiedEmail tokenEmail() {
        return jwt -> Boolean.TRUE.equals(jwt.getClaims().get("email_verified"))
                ? jwt.getClaimAsString("email") : null;
    }

    @Bean
    SecurityFilterChain apiEndpoints(HttpSecurity http, ObjectProvider<JwtDecoder> decoders,
                                     org.springframework.core.env.Environment environment) throws Exception {
        JwtDecoder decoder = decoders.getIfAvailable(() -> token -> {
            throw new BadJwtException("No trusted JWT issuer configured");
        });
        var converter = new JwtAuthenticationConverter();
        boolean cognito = environment.matchesProfiles("cognito");
        converter.setJwtGrantedAuthoritiesConverter(jwt -> authorities(jwt, cognito));

        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(decoder)
                        .jwtAuthenticationConverter(converter)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/v1/health", "/swagger-ui.html", "/swagger-ui/**",
                                "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml",
                                "/actuator/health/**", "/actuator/metrics/**", "/actuator/prometheus").permitAll()
                        .requestMatchers("/api/v1/admin/dead-letters/**")
                            .hasAnyAuthority("ROLE_ADMIN", "SCOPE_nexus.admin")
                        .requestMatchers(HttpMethod.GET, "/api/v1/products/**")
                            .hasAnyRole("ADMIN", "CUSTOMER", "WAREHOUSE_MANAGER", "SUPPORT_AGENT")
                        .requestMatchers("/api/v1/products/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/inventory/**").hasRole("WAREHOUSE_MANAGER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/orders").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.GET, "/api/v1/orders/*").hasAnyRole("CUSTOMER", "SUPPORT_AGENT")
                        .anyRequest().denyAll());
        return http.build();
    }

    private Collection<GrantedAuthority> authorities(Jwt jwt, boolean cognito) {
        if (jwt.getClaimAsString("iss") == null || jwt.getSubject() == null || jwt.getSubject().isBlank() || jwt.getExpiresAt() == null) {
            throw new InvalidBearerTokenException("Missing issuer, subject or expiration");
        }
        var authorities = new HashSet<GrantedAuthority>();
        if (!cognito) authorities.addAll(new JwtGrantedAuthoritiesConverter().convert(jwt));
        if (jwt.getClaims().get(cognito ? "cognito:groups" : "roles") instanceof List<?> roles) {
            for (Object role : roles) {
                if (role instanceof String name && ROLES.contains(name)) {
                    authorities.add(new SimpleGrantedAuthority("ROLE_" + name));
                }
            }
        }
        return authorities;
    }
}

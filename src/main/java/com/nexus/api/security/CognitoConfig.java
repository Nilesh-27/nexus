package com.nexus.api.security;

import io.swagger.v3.oas.models.security.*;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

@Configuration(proxyBeanMethods = false)
@Profile("cognito")
public class CognitoConfig {
    @Bean
    JwtDecoder cognitoDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String keys,
            @Value("${nexus.cognito.client-id}") String clientId) {
        if (clientId.isBlank()) throw new IllegalArgumentException("Cognito client ID is required");
        var decoder = NimbusJwtDecoder.withJwkSetUri(keys).build();
        // Cognito access tokens identify the app client with client_id.
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new JwtClaimValidator<String>("token_use", "access"::equals),
                new JwtClaimValidator<String>("client_id", clientId::equals)));
        return decoder;
    }

    @Bean
    VerifiedEmail cognitoEmail(@Value("${nexus.cognito.user-info}") String endpoint) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);
        var client = RestClient.builder().requestFactory(factory).build();
        return jwt -> {
            var profile = client.get().uri(endpoint).headers(h -> h.setBearerAuth(jwt.getTokenValue()))
                    .retrieve().body(UserInfo.class);
            if (profile == null || !jwt.getSubject().equals(profile.sub())
                    || !"true".equals(profile.email_verified())) return null;
            return profile.email();
        };
    }

    record UserInfo(String sub, String email, String email_verified) {}

    @Bean
    OpenApiCustomizer cognitoLogin(@Value("${nexus.cognito.domain}") String domain) {
        return api -> {
            var flow = new OAuthFlow().authorizationUrl(domain + "/oauth2/authorize")
                    .tokenUrl(domain + "/oauth2/token")
                    .scopes(new Scopes().addString("openid", "Identity").addString("email", "Verified email"));
            api.getComponents().addSecuritySchemes("cognito", new SecurityScheme()
                    .type(SecurityScheme.Type.OAUTH2).flows(new OAuthFlows().authorizationCode(flow)));
            api.addSecurityItem(new SecurityRequirement().addList("cognito", java.util.List.of("openid", "email")));
        };
    }
}

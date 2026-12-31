package com.nexus.api.security;

import com.nexus.api.inventory.InventoryService;
import com.nexus.api.inventory.dto.StockRequest;
import com.nexus.api.product.domain.Product;
import com.nexus.api.product.repository.ProductRepository;
import com.nimbusds.jwt.JWTClaimsSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.profiles.include=cognito", "nexus.cognito.client-id=test-client",
        "nexus.cognito.domain=https://login.example"})
@AutoConfigureMockMvc
@Transactional
class CognitoAccessTest extends SignedTokenTest {
    @DynamicPropertySource
    static void userInfo(DynamicPropertyRegistry props) {
        props.add("nexus.cognito.user-info", () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/userinfo");
    }

    private JWTClaimsSet.Builder access(String group) {
        return new JWTClaimsSet.Builder().issuer(ISSUER).subject("alice")
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim("token_use", "access").claim("client_id", "test-client")
                .claim("cognito:groups", List.of(group)).claim("scope", "openid email");
    }

    @Test
    void checksClientAndTokenTypeAndOnlyTrustsCognitoGroups() throws Exception {
        String path = "/api/v1/admin/dead-letters";
        mvc.perform(get(path).header("Authorization", bearer(access("ADMIN"), key))).andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization", bearer(access("CUSTOMER")
                .claim("roles", List.of("ADMIN")).claim("scope", "nexus.admin"), key)))
                .andExpect(status().isForbidden());
        for (var claims : List.of(access("ADMIN").claim("token_use", "id"),
                access("ADMIN").claim("client_id", "other"), access("ADMIN").issuer("https://wrong.example"))) {
            mvc.perform(get(path).header("Authorization", bearer(claims, key))).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void customerCanBrowseButCannotInspectFailedEmails() throws Exception {
        String token = bearer(access("CUSTOMER"), key);
        mvc.perform(get("/api/v1/products").header("Authorization", token))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/dead-letters").header("Authorization", token))
                .andExpect(status().isForbidden());
    }

    @Test
    void swaggerUsesAuthorizationCodeAndPkce() throws Exception {
        mvc.perform(get("/swagger-ui/oauth2-redirect.html")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.cognito.flows.authorizationCode.authorizationUrl")
                        .value("https://login.example/oauth2/authorize"))
                .andExpect(jsonPath("$.components.securitySchemes.cognito.flows.authorizationCode.tokenUrl")
                        .value("https://login.example/oauth2/token"));
        mvc.perform(get("/swagger-ui/swagger-initializer.js")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("test-client")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("usePkceWithAuthorizationCodeGrant")));
    }

    @Test
    void checkoutRequiresMatchingVerifiedUserInfo(
            @Autowired ProductRepository products, @Autowired InventoryService inventory) throws Exception {
        UUID id = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
        inventory.receive(UUID.randomUUID(), new StockRequest(id, "BER", 4));
        String body = """
                {"items":[{"productId":"%s","warehouseCode":"BER","quantity":2}]}
                """.formatted(id);
        String token = bearer(access("CUSTOMER"), key);
        var profile = new AtomicReference<String>();
        server.createContext("/userinfo", exchange -> {
            try (exchange) {
                byte[] json = profile.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(token.equals(exchange.getRequestHeaders().getFirst("Authorization")) ? 200 : 401, json.length);
                exchange.getResponseBody().write(json);
            }
        });
        String format = "{\"sub\":\"%s\",\"email\":\"alice@example.test\",\"email_verified\":%s}";
        for (String invalid : List.of(format.formatted("bob", true), format.formatted("alice", false))) {
            profile.set(invalid);
            mvc.perform(post("/api/v1/orders").header("Authorization", token)
                    .contentType("application/json").content(body)).andExpect(status().isForbidden());
        }
        profile.set(format.formatted("alice", true));
        mvc.perform(post("/api/v1/orders").header("Authorization", token)
                .contentType("application/json").content(body)).andExpect(status().isCreated());
    }
}

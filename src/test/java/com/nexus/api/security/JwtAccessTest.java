package com.nexus.api.security;

import com.nexus.api.inventory.InventoryService;
import com.nexus.api.inventory.dto.StockRequest;
import com.nexus.api.product.domain.Product;
import com.nexus.api.product.repository.ProductRepository;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class JwtAccessTest extends SignedTokenTest {
    private static final String PRODUCTS = "/api/v1/products";
    private static final String ORDERS = "/api/v1/orders";
    private static final String DLQ = "/api/v1/admin/dead-letters";

    @Test
    void rejectsUntrustedCredentials() throws Exception {
        mvc.perform(get("/api/v1/health")).andExpect(status().isOk());
        mvc.perform(get(PRODUCTS).header("X-Role", "ADMIN")).andExpect(status().isUnauthorized());
        for (String token : List.of(
                bearer(claims("ADMIN").issuer("https://other.example"), key),
                bearer(claims("ADMIN").audience("other-service"), key),
                bearer(claims("ADMIN").expirationTime(Date.from(Instant.now().minusSeconds(300))), key),
                bearer(claims("ADMIN").expirationTime(null), key),
                bearer(claims("ADMIN").subject(null), key),
                bearer(claims("ADMIN"), new RSAKeyGenerator(2048).generate()))) {
            mvc.perform(get(PRODUCTS).header("Authorization", token)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void enforcesLeastPrivilege() throws Exception {
        performAs("ADMIN", get(DLQ)).andExpect(status().isOk());
        performAs("UNKNOWN", get(PRODUCTS)).andExpect(status().isForbidden());
        for (String role : List.of("CUSTOMER", "WAREHOUSE_MANAGER", "SUPPORT_AGENT")) {
            performAs(role, get(PRODUCTS)).andExpect(status().isOk());
            performAs(role, post(PRODUCTS).header("X-Role", "ADMIN")).andExpect(status().isForbidden());
            performAs(role, get(DLQ)).andExpect(status().isForbidden());
        }
        for (String role : List.of("ADMIN", "CUSTOMER", "SUPPORT_AGENT")) {
            performAs(role, post("/api/v1/inventory/reserve")).andExpect(status().isForbidden());
        }
        performAs("SUPPORT_AGENT", post(ORDERS)).andExpect(status().isForbidden());
    }

    @Test
    void checkoutRequiresVerifiedEmailAndProtectsOwnership(
            @Autowired ProductRepository products, @Autowired InventoryService inventory) throws Exception {
        UUID id = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
        inventory.receive(UUID.randomUUID(), new StockRequest(id, "BER", 4));
        String body = """
                {"items":[{"productId":"%s","warehouseCode":"BER","quantity":2}]}
                """.formatted(id);
        mvc.perform(post(ORDERS).contentType("application/json").content(body)
                .header("Authorization", bearer(claims("CUSTOMER").claim("email_verified", false), key)))
                .andExpect(status().isForbidden());
        String location = performAs("CUSTOMER", post(ORDERS).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        assertNotNull(location);
        performAs("CUSTOMER", get(location)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].quantity").value(2));
        mvc.perform(get(location).header("Authorization", bearer(claims("CUSTOMER").subject("bob"), key)))
                .andExpect(status().isNotFound());
        mvc.perform(get(location).header("Authorization", bearer(claims("SUPPORT_AGENT").subject("support"), key)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.customerEmail").doesNotExist());
        performAs("WAREHOUSE_MANAGER", get(location)).andExpect(status().isForbidden());
    }
}

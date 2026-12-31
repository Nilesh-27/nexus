package com.nexus.api.inventory;

import com.nexus.api.product.domain.Product;
import com.nexus.api.product.repository.ProductRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class InventoryControllerTest extends com.nexus.api.security.SignedTokenTest {
    private static final String BASE = "/api/v1/inventory/";

    @Autowired ProductRepository products;
    @Autowired EntityManager entityManager;
    private UUID id;

    @BeforeEach
    void createProduct() {
        id = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
    }

    private ResultActions change(String operation, long quantity) throws Exception {
        return change(operation, UUID.randomUUID(), quantity);
    }

    private ResultActions reserve(UUID key, long quantity) throws Exception {
        return change("reserve", key, quantity);
    }

    private ResultActions change(String operation, UUID key, long quantity) throws Exception {
        return performAs("WAREHOUSE_MANAGER", post(BASE + operation).header("Idempotency-Key", key.toString())
                .contentType(APPLICATION_JSON).content("""
                {"productId":"%s","warehouseCode":" ber ","quantity":%d}
                """.formatted(id, quantity)));
    }

    @Test
    void receivingOneShipmentTwiceAddsOnlyOneHundredUnits() throws Exception {
        UUID key = UUID.randomUUID();
        change("receive", key, 100).andExpect(status().isOk());
        change("receive", key, 100).andExpect(status().isOk()).andExpect(jsonPath("$.onHand").value(100));
        availability("BER").andExpect(jsonPath("$.onHand").value(100));
        change("receive", UUID.randomUUID(), 100).andExpect(jsonPath("$.onHand").value(200));
        change("receive", key, 100).andExpect(jsonPath("$.onHand").value(100));
        availability("BER").andExpect(jsonPath("$.onHand").value(200));
    }

    @Test
    void replayingAReleaseDoesNotReleaseMoreUnits() throws Exception {
        change("receive", 100).andExpect(status().isOk());
        change("reserve", 30).andExpect(status().isOk());
        UUID key = UUID.randomUUID();
        change("release", key, 20).andExpect(jsonPath("$.reserved").value(10));
        change("release", key, 20).andExpect(status().isOk()).andExpect(jsonPath("$.reserved").value(10));
        availability("BER").andExpect(jsonPath("$.available").value(90));
    }

    @Test
    void changingOperationConflictsEvenWithIdenticalPayload() throws Exception {
        UUID key = UUID.randomUUID();
        change("receive", key, 100).andExpect(status().isOk());
        change("reserve", key, 100).andExpect(status().isConflict());
        availability("BER").andExpect(jsonPath("$.reserved").value(0));
    }

    @Test
    void replaysOriginalResponseEvenAfterAnotherReservation() throws Exception {
        change("receive", 20).andExpect(status().isOk());
        UUID key = UUID.randomUUID();
        String original = reserve(key, 5).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        reserve(UUID.randomUUID(), 5).andExpect(jsonPath("$.reserved").value(10));
        reserve(key, 5).andExpect(status().isOk()).andExpect(content().string(original));
        availability("BER").andExpect(jsonPath("$.reserved").value(10));
    }

    @Test
    void rejectsChangingFiveToTenForTheSameKey() throws Exception {
        change("receive", 20).andExpect(status().isOk());
        UUID key = UUID.randomUUID();
        reserve(key, 5).andExpect(status().isOk());
        reserve(key, 10).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Idempotency key already used for a different inventory request"));
        availability("BER").andExpect(jsonPath("$.reserved").value(5));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"receive", "reserve", "release"})
    void requiresUuidKey(String operation) throws Exception {
        String body = """
                {"productId":"%s","warehouseCode":"BER","quantity":1}
                """.formatted(id);
        performAs("WAREHOUSE_MANAGER", post(BASE + operation).contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        performAs("WAREHOUSE_MANAGER", post(BASE + operation).header("Idempotency-Key", "invalid")
                .contentType(APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
    }

    private ResultActions availability(String warehouse) throws Exception {
        return performAs("WAREHOUSE_MANAGER", get(BASE + "availability").param("productId", id.toString())
                .param("warehouseCode", warehouse));
    }

    @Test
    void listsOnlyTheRequestedProductsWarehousesInCodeOrder() throws Exception {
        performAs("WAREHOUSE_MANAGER", post(BASE + "receive").header("Idempotency-Key", UUID.randomUUID().toString()).contentType(APPLICATION_JSON).content("""
                {"productId":"%s","warehouseCode":"MUC","quantity":20}
                """.formatted(id))).andExpect(status().isOk());
        change("receive", 10).andExpect(status().isOk());
        change("reserve", 3).andExpect(status().isOk());
        var other = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                "Printer", null, BigDecimal.ONE, "EUR"));
        entityManager.persist(new Inventory(other.getId(), "HAM"));
        entityManager.flush();
        entityManager.clear();

        performAs("WAREHOUSE_MANAGER", get(BASE + "products/{productId}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].warehouseCode").value("BER"))
                .andExpect(jsonPath("$[0].available").value(7))
                .andExpect(jsonPath("$[1].warehouseCode").value("MUC"))
                .andExpect(jsonPath("$[1].available").value(20));
    }

    @Test
    void distinguishesNoStockFromUnknownProduct() throws Exception {
        performAs("WAREHOUSE_MANAGER", get(BASE + "products/{productId}", id))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        performAs("WAREHOUSE_MANAGER", get(BASE + "products/{productId}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    private ResultActions total(UUID productId) throws Exception {
        return performAs("WAREHOUSE_MANAGER", get(BASE + "products/{productId}/total-available", productId));
    }

    @Test
    void sumsOnlyAvailableUnitsForTheRequestedProduct() throws Exception {
        change("receive", 10).andExpect(status().isOk());
        change("reserve", 3).andExpect(status().isOk());
        Inventory munich = new Inventory(id, "MUC");
        munich.receive(20);
        entityManager.persist(munich);
        Product other = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                "Printer", null, BigDecimal.ONE, "EUR"));
        Inventory unrelated = new Inventory(other.getId(), "BER");
        unrelated.receive(100);
        entityManager.persist(unrelated);
        entityManager.flush();
        entityManager.clear();

        total(id).andExpect(status().isOk()).andExpect(content().string("27"));
    }

    @Test
    void returnsZeroForNoBalancesAndNotFoundForUnknownProduct() throws Exception {
        total(id).andExpect(status().isOk()).andExpect(content().string("0"));
        total(UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    void rejectsOverflowInsteadOfReturningNegativeStock() throws Exception {
        change("receive", Long.MAX_VALUE).andExpect(status().isOk());
        Inventory extra = new Inventory(id, "MUC");
        extra.receive(1);
        entityManager.persist(extra);
        total(id).andExpect(status().isConflict());
    }

    @Test
    void persistsReceiptsReservationsAndReleases() throws Exception {
        change("receive", 10).andExpect(status().isOk())
                .andExpect(jsonPath("$.warehouseCode").value("BER"));
        change("receive", 5).andExpect(jsonPath("$.onHand").value(15));
        change("reserve", 6).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(9));
        change("release", 2).andExpect(status().isOk()).andExpect(jsonPath("$.reserved").value(4));

        // Force the GET to read the database instead of the managed entity.
        entityManager.flush();
        entityManager.clear();
        availability("BER").andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(id.toString()))
                .andExpect(jsonPath("$.onHand").value(15))
                .andExpect(jsonPath("$.reserved").value(4))
                .andExpect(jsonPath("$.available").value(11));
    }

    @Test
    void rejectsOverReservation() throws Exception {
        change("receive", 5).andExpect(status().isOk());
        change("reserve", 6).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Insufficient available stock"));
    }

    @Test
    void rejectsExcessRelease() throws Exception {
        change("receive", 5).andExpect(status().isOk());
        change("release", 1).andExpect(status().isConflict());
    }

    @Test
    void validatesRequestFields() throws Exception {
        performAs("WAREHOUSE_MANAGER", post(BASE + "receive").header("Idempotency-Key", UUID.randomUUID().toString()).contentType(APPLICATION_JSON).content("""
                {"warehouseCode":" ","quantity":0}
                """)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.productId").exists())
                .andExpect(jsonPath("$.errors.warehouseCode").exists())
                .andExpect(jsonPath("$.errors.quantity").exists());
        availability(" ").andExpect(status().isBadRequest());
    }

    @Test
    void reportsMissingWarehouseStock() throws Exception {
        change("receive", 1).andExpect(status().isOk());
        availability("MUC").andExpect(status().isNotFound());
    }

    @Test
    void rejectsReceiptForUnknownProduct() throws Exception {
        id = UUID.randomUUID();
        change("receive", 1).andExpect(status().isNotFound());
    }
}

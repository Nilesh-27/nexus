package com.nexus.api.inventory;

import com.nexus.api.product.domain.Product;
import com.nexus.api.product.repository.ProductRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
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
class InventoryControllerTest {
    private static final String BASE = "/api/v1/inventory/";
    @Autowired MockMvc mvc;
    @Autowired ProductRepository products;
    @Autowired EntityManager entityManager;
    private UUID id;

    @BeforeEach
    void createProduct() {
        id = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                "Scanner", null, BigDecimal.TEN, "EUR")).getId();
    }

    private ResultActions change(String operation, long quantity) throws Exception {
        return mvc.perform(post(BASE + operation).contentType(APPLICATION_JSON).content("""
                {"productId":"%s","warehouseCode":" ber ","quantity":%d}
                """.formatted(id, quantity)));
    }

    private ResultActions availability(String warehouse) throws Exception {
        return mvc.perform(get(BASE + "availability").param("productId", id.toString())
                .param("warehouseCode", warehouse));
    }

    @Test
    void listsOnlyTheRequestedProductsWarehousesInCodeOrder() throws Exception {
        mvc.perform(post(BASE + "receive").contentType(APPLICATION_JSON).content("""
                {"productId":"%s","warehouseCode":"MUC","quantity":20}
                """.formatted(id))).andExpect(status().isOk());
        change("receive", 10).andExpect(status().isOk());
        change("reserve", 3).andExpect(status().isOk());
        var other = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                "Printer", null, BigDecimal.ONE, "EUR"));
        entityManager.persist(new Inventory(other.getId(), "HAM"));
        entityManager.flush();
        entityManager.clear();

        mvc.perform(get(BASE + "products/{productId}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].warehouseCode").value("BER"))
                .andExpect(jsonPath("$[0].available").value(7))
                .andExpect(jsonPath("$[1].warehouseCode").value("MUC"))
                .andExpect(jsonPath("$[1].available").value(20));
    }

    @Test
    void distinguishesNoStockFromUnknownProduct() throws Exception {
        mvc.perform(get(BASE + "products/{productId}", id))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(BASE + "products/{productId}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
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
        mvc.perform(post(BASE + "receive").contentType(APPLICATION_JSON).content("""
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

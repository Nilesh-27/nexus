package com.nexus.api.product.repository;

import com.nexus.api.product.domain.Product;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@AutoConfigureTestDatabase(
        replace = AutoConfigureTestDatabase.Replace.NONE
)
class ProductRepositoryTest {

    @Autowired
    private ProductRepository productRepository;

    @Test
    void shouldSaveAndFindProductBySkuIgnoringCase() {

        Product product = new Product(
                "NX-SKU-001",
                "Industrial Barcode Scanner",
                "Handheld barcode scanner for warehouse operations",
                new BigDecimal("149.9900"),
                "EUR"
        );

        Product savedProduct = productRepository.saveAndFlush(product);

        assertNotNull(savedProduct.getId());
        assertNotNull(savedProduct.getCreatedAt());
        assertNotNull(savedProduct.getUpdatedAt());

        Product foundProduct = productRepository
                .findBySkuIgnoreCase("nx-sku-001")
                .orElseThrow();

        assertEquals(savedProduct.getId(), foundProduct.getId());

        assertEquals(
                new BigDecimal("149.9900"),
                foundProduct.getUnitPrice()
        );

        assertEquals("EUR", foundProduct.getCurrency());
        assertTrue(foundProduct.isActive());
    }
}
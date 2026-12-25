package com.nexus.api.product.service;

import com.nexus.api.product.dto.CreateProductRequest;
import com.nexus.api.product.dto.UpdateProductRequest;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class ProductServiceTest {
    @Autowired
    private ProductService service;

    private final String sku = "TEST-" + UUID.randomUUID();

    private CreateProductRequest request(String code) {
        return new CreateProductRequest(code, " Scanner ", null, BigDecimal.TEN, "EUR");
    }

    @Test
    void createsAndUpdatesWithoutChangingSku() {
        var created = service.create(request(" " + sku + " "));
        assertNotNull(created.id());
        assertEquals("Scanner", created.name());
        assertTrue(created.active());
        assertNotNull(created.createdAt());

        var updated = service.update(created.id(),
                new UpdateProductRequest("Reader", "Portable", BigDecimal.ZERO, "USD"));
        assertEquals(sku, updated.sku());
        assertEquals("Reader", updated.name());
        assertEquals(BigDecimal.ZERO, updated.unitPrice());
        assertEquals("USD", updated.currency());
        assertEquals(updated, service.get(created.id()));
    }

    @Test
    void rejectsDuplicateIgnoringCaseAndOuterSpaces() {
        service.create(request(sku));
        assertThrows(DuplicateSkuException.class,
                () -> service.create(request(" " + sku.toLowerCase() + " ")));
    }

    @Test
    void filtersByStatusAndAllowsReactivation() {
        var id = service.create(request(sku)).id();
        var page = PageRequest.of(0, 10, Sort.by("sku"));
        long active = service.list(true, page).getTotalElements();
        long inactive = service.list(false, page).getTotalElements();
        assertFalse(service.setActive(id, false).active());
        assertEquals(active - 1, service.list(true, page).getTotalElements());
        assertEquals(inactive + 1, service.list(false, page).getTotalElements());
        assertTrue(service.setActive(id, true).active());
        assertEquals(active, service.list(true, page).getTotalElements());
    }

    @Test
    void rejectsInvalidInputBeforeWriting() {
        assertThrows(ConstraintViolationException.class, () -> service.create(request(" ")));
        assertThrows(ConstraintViolationException.class, () -> service.create(
                new CreateProductRequest(sku, "Scanner", null, new BigDecimal("-1"), "EUR")));
        assertThrows(ConstraintViolationException.class, () -> service.update(UUID.randomUUID(),
                new UpdateProductRequest("Reader", null, new BigDecimal("1.00001"), "EUR")));
        assertThrows(ConstraintViolationException.class, () -> service.update(UUID.randomUUID(),
                new UpdateProductRequest("Reader", null, BigDecimal.ONE, "eur")));
    }

    @Test
    void reportsMissingProduct() {
        assertThrows(ProductNotFoundException.class, () -> service.get(UUID.randomUUID()));
    }
}

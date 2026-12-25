package com.nexus.api.inventory;

import com.nexus.api.product.domain.Product;
import com.nexus.api.product.repository.ProductRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class InventoryTest {
    @Autowired InventoryRepository inventory;
    @Autowired ProductRepository products;
    @Autowired EntityManager entityManager;

    @Test
    void enforcesStockLimits() {
        var stock = new Inventory(UUID.randomUUID(), "BER");
        stock.receive(10);
        stock.reserve(8);
        assertThrows(IllegalStateException.class, () -> stock.reserve(3));
        assertThrows(IllegalStateException.class, () -> stock.release(9));
        assertThrows(IllegalArgumentException.class, () -> stock.receive(-1));
        assertThrows(IllegalArgumentException.class, () -> stock.reserve(0));
        assertThrows(IllegalArgumentException.class, () -> stock.release(-1));
        stock.release(2);
        assertEquals(10, stock.getOnHand());
        assertEquals(6, stock.getReserved());
        assertEquals(4, stock.available());
    }

    @Test
    void isolatesWarehousesAndRejectsStaleReservations() {
        var product = products.saveAndFlush(new Product(UUID.randomUUID().toString(),
                "Scanner", null, BigDecimal.TEN, "EUR"));
        UUID id = product.getId();
        var first = new Inventory(id, " ber ");
        first.receive(5);
        inventory.saveAndFlush(first);
        inventory.saveAndFlush(new Inventory(id, "MUC"));
        entityManager.clear();

        var second = inventory.findByProductIdAndWarehouseCodeIgnoreCase(id, "ber").orElseThrow();
        second.reserve(4);
        inventory.flush();
        entityManager.clear();

        assertEquals(1, inventory.findByProductIdAndWarehouseCodeIgnoreCase(id, "BER").orElseThrow().available());
        assertEquals(0, inventory.findByProductIdAndWarehouseCodeIgnoreCase(id, "MUC").orElseThrow().available());
        first.reserve(4);
        assertThrows(OptimisticLockingFailureException.class, () -> inventory.saveAndFlush(first));
    }
}

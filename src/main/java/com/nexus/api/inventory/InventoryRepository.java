package com.nexus.api.inventory;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

public interface InventoryRepository extends JpaRepository<Inventory, UUID> {
    Optional<Inventory> findByProductIdAndWarehouseCodeIgnoreCase(UUID productId, String warehouseCode);
    List<Inventory> findAllByProductId(UUID productId);
}

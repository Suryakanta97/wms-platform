package com.wms.inventory.repository;

import com.wms.inventory.model.InventoryStock;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface InventoryStockRepository extends MongoRepository<InventoryStock, String> {
    List<InventoryStock> findByTenantId(String tenantId);
    Optional<InventoryStock> findByIdAndTenantId(String id, String tenantId);
}

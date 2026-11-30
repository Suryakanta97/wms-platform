package com.wms.inventory.stock.repository;

import com.wms.inventory.stock.model.InventoryTransaction;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface InventoryTransactionRepository extends MongoRepository<InventoryTransaction, String> {

    List<InventoryTransaction> findByTenantIdAndWarehouseIdOrderByOccurredAtDesc(
            String tenantId, String warehouseId);

    List<InventoryTransaction> findByTenantIdAndWarehouseIdAndSkuCodeOrderByOccurredAtDesc(
            String tenantId, String warehouseId, String skuCode);

    List<InventoryTransaction> findByTenantIdAndWarehouseIdAndLpnOrderByOccurredAtDesc(
            String tenantId, String warehouseId, String lpn);
}
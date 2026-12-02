package com.wms.inventory.kitting.repository;

import com.wms.inventory.kitting.model.KitBillOfMaterials;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface KitBillOfMaterialsRepository extends MongoRepository<KitBillOfMaterials, String> {

    List<KitBillOfMaterials> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<KitBillOfMaterials> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<KitBillOfMaterials> findByTenantIdAndWarehouseIdAndBomCode(
            String tenantId, String warehouseId, String bomCode);

    Optional<KitBillOfMaterials> findFirstByTenantIdAndWarehouseIdAndKitSkuCodeAndStatus(
            String tenantId, String warehouseId, String kitSkuCode, String status);
}
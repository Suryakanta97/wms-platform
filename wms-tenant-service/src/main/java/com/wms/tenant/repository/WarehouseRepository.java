package com.wms.tenant.repository;

import com.wms.tenant.model.Warehouse;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface WarehouseRepository extends MongoRepository<Warehouse, String> {
    List<Warehouse> findByTenantId(String tenantId);
    Optional<Warehouse> findByTenantIdAndWarehouseCode(String tenantId, String warehouseCode);
}
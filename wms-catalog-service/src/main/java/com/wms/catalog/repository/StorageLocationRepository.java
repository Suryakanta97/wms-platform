package com.wms.catalog.repository;

import com.wms.catalog.model.StorageLocation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface StorageLocationRepository extends MongoRepository<StorageLocation, String> {
    List<StorageLocation> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);
    List<StorageLocation> findByTenantIdAndWarehouseIdAndLocationTypeAndLockedFalse(
            String tenantId, String warehouseId, String locationType);
    Optional<StorageLocation> findByTenantIdAndWarehouseIdAndLocationCode(
            String tenantId, String warehouseId, String locationCode);
}
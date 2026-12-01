package com.wms.picking.cartonization.repository;

import com.wms.picking.cartonization.model.CartonType;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface CartonTypeRepository extends MongoRepository<CartonType, String> {

    List<CartonType> findByTenantIdAndWarehouseIdAndActiveTrue(String tenantId, String warehouseId);

    List<CartonType> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    Optional<CartonType> findByTenantIdAndWarehouseIdAndCartonCode(
            String tenantId, String warehouseId, String cartonCode);
}
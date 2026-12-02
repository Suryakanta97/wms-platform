package com.wms.putaway.slotting.repository;

import com.wms.putaway.slotting.model.SlottingOptimizationRun;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface SlottingOptimizationRunRepository extends MongoRepository<SlottingOptimizationRun, String> {

    List<SlottingOptimizationRun> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<SlottingOptimizationRun> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<SlottingOptimizationRun> findByTenantIdAndWarehouseIdAndRunNumber(
            String tenantId, String warehouseId, String runNumber);
}
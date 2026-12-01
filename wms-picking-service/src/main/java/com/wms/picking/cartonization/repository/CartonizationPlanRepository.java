package com.wms.picking.cartonization.repository;

import com.wms.picking.cartonization.model.CartonizationPlan;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface CartonizationPlanRepository extends MongoRepository<CartonizationPlan, String> {

    List<CartonizationPlan> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<CartonizationPlan> findByTenantIdAndWarehouseIdAndWaveNumber(
            String tenantId, String warehouseId, String waveNumber);

    Optional<CartonizationPlan> findByTenantIdAndWarehouseIdAndPlanNumber(
            String tenantId, String warehouseId, String planNumber);

    Optional<CartonizationPlan> findFirstByTenantIdAndWarehouseIdAndOrderNumberAndStatusInOrderByCreatedAtDesc(
            String tenantId, String warehouseId, String orderNumber, List<String> statuses);
}
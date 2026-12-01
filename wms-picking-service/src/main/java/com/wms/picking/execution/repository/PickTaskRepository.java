package com.wms.picking.execution.repository;

import com.wms.picking.execution.model.PickTask;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PickTaskRepository extends MongoRepository<PickTask, String> {

    List<PickTask> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<PickTask> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<PickTask> findByTenantIdAndWarehouseIdAndWaveNumber(
            String tenantId, String warehouseId, String waveNumber);

    List<PickTask> findByTenantIdAndWarehouseIdAndAssignedOperatorIdAndStatusIn(
            String tenantId, String warehouseId, String assignedOperatorId, List<String> statuses);

    Optional<PickTask> findByTenantIdAndWarehouseIdAndPickTaskNumber(
            String tenantId, String warehouseId, String pickTaskNumber);
}
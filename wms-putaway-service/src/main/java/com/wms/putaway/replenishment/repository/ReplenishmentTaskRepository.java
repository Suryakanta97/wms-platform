package com.wms.putaway.replenishment.repository;

import com.wms.putaway.replenishment.model.ReplenishmentTask;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface ReplenishmentTaskRepository extends MongoRepository<ReplenishmentTask, String> {

    List<ReplenishmentTask> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<ReplenishmentTask> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<ReplenishmentTask> findByTenantIdAndWarehouseIdAndAssignedOperatorIdAndStatusIn(
            String tenantId, String warehouseId, String assignedOperatorId, List<String> statuses);

    List<ReplenishmentTask> findByTenantIdAndWarehouseIdAndSkuCodeAndDestinationPickLocationCodeAndStatusIn(
            String tenantId, String warehouseId, String skuCode, String destinationPickLocationCode, List<String> statuses);

    Optional<ReplenishmentTask> findByTenantIdAndWarehouseIdAndTaskNumber(
            String tenantId, String warehouseId, String taskNumber);
}
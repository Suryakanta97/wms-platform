package com.wms.putaway.directed.repository;

import com.wms.putaway.directed.model.PutawayTask;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PutawayTaskRepository extends MongoRepository<PutawayTask, String> {

    List<PutawayTask> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<PutawayTask> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<PutawayTask> findByTenantIdAndWarehouseIdAndAssignedOperatorIdAndStatusIn(
            String tenantId, String warehouseId, String assignedOperatorId, List<String> statuses);

    Optional<PutawayTask> findByTenantIdAndWarehouseIdAndTaskNumber(
            String tenantId, String warehouseId, String taskNumber);

    /**
     * Prevents creating duplicate active putaway tasks for the same LPN.
     */
    Optional<PutawayTask> findFirstByTenantIdAndWarehouseIdAndLpnAndStatusIn(
            String tenantId, String warehouseId, String lpn, List<String> activeStatuses);
}
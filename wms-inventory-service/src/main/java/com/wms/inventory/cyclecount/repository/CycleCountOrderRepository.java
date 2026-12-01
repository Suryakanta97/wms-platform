package com.wms.inventory.cyclecount.repository;

import com.wms.inventory.cyclecount.model.CycleCountOrder;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface CycleCountOrderRepository extends MongoRepository<CycleCountOrder, String> {

    List<CycleCountOrder> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<CycleCountOrder> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<CycleCountOrder> findByTenantIdAndWarehouseIdAndAssignedOperatorIdAndStatusIn(
            String tenantId, String warehouseId, String operatorId, List<String> activeStatuses);

    Optional<CycleCountOrder> findByTenantIdAndWarehouseIdAndCountNumber(
            String tenantId, String warehouseId, String countNumber);
}
package com.wms.inventory.kitting.repository;

import com.wms.inventory.kitting.model.KittingWorkOrder;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface KittingWorkOrderRepository extends MongoRepository<KittingWorkOrder, String> {

    List<KittingWorkOrder> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<KittingWorkOrder> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<KittingWorkOrder> findByTenantIdAndWarehouseIdAndWorkOrderNumber(
            String tenantId, String warehouseId, String workOrderNumber);
}
package com.wms.shipping.yard.repository;

import com.wms.shipping.yard.model.YardJockeyMoveTask;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface YardJockeyMoveTaskRepository extends MongoRepository<YardJockeyMoveTask, String> {

    List<YardJockeyMoveTask> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<YardJockeyMoveTask> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<YardJockeyMoveTask> findByTenantIdAndWarehouseIdAndMoveTaskNumber(
            String tenantId, String warehouseId, String moveTaskNumber);
}
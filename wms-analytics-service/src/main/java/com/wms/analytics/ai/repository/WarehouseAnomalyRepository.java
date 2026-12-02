package com.wms.analytics.ai.repository;

import com.wms.analytics.ai.model.WarehouseAnomalyFinding;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface WarehouseAnomalyRepository extends MongoRepository<WarehouseAnomalyFinding, String> {

    List<WarehouseAnomalyFinding> findByTenantIdAndWarehouseIdOrderByDetectedAtDesc(
            String tenantId, String warehouseId);

    List<WarehouseAnomalyFinding> findByTenantIdAndWarehouseIdAndStatusOrderByDetectedAtDesc(
            String tenantId, String warehouseId, String status);

    Optional<WarehouseAnomalyFinding> findByTenantIdAndWarehouseIdAndAnomalyNumber(
            String tenantId, String warehouseId, String anomalyNumber);
}
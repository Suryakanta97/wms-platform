package com.wms.analytics.ai.repository;

import com.wms.analytics.ai.model.DynamicSafetyStockRecommendation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface DynamicSafetyStockRepository extends MongoRepository<DynamicSafetyStockRecommendation, String> {

    List<DynamicSafetyStockRecommendation> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<DynamicSafetyStockRecommendation> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<DynamicSafetyStockRecommendation> findByTenantIdAndWarehouseIdAndRecommendationNumber(
            String tenantId, String warehouseId, String recommendationNumber);
}
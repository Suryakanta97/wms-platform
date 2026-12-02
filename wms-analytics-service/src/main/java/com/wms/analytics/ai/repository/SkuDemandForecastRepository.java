package com.wms.analytics.ai.repository;

import com.wms.analytics.ai.model.SkuDemandForecast;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface SkuDemandForecastRepository extends MongoRepository<SkuDemandForecast, String> {

    List<SkuDemandForecast> findByTenantIdAndWarehouseIdOrderByProjectedDailyDemandP50Desc(
            String tenantId, String warehouseId);

    Optional<SkuDemandForecast> findFirstByTenantIdAndWarehouseIdAndSkuCodeOrderByGeneratedAtDesc(
            String tenantId, String warehouseId, String skuCode);
}
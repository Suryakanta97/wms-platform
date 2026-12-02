package com.wms.analytics.ai.repository;

import com.wms.analytics.ai.model.SkuDailyDemandHistory;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SkuDailyDemandHistoryRepository extends MongoRepository<SkuDailyDemandHistory, String> {

    List<SkuDailyDemandHistory> findByTenantIdAndWarehouseIdAndDemandDateBetweenOrderByDemandDateAsc(
            String tenantId, String warehouseId, LocalDate startDate, LocalDate endDate);

    List<SkuDailyDemandHistory> findByTenantIdAndWarehouseIdAndSkuCodeAndDemandDateBetweenOrderByDemandDateAsc(
            String tenantId, String warehouseId, String skuCode, LocalDate startDate, LocalDate endDate);

    Optional<SkuDailyDemandHistory> findByTenantIdAndWarehouseIdAndSkuCodeAndDemandDate(
            String tenantId, String warehouseId, String skuCode, LocalDate demandDate);
}
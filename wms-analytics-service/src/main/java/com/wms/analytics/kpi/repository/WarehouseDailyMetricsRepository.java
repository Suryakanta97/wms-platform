package com.wms.analytics.kpi.repository;

import com.wms.analytics.kpi.model.WarehouseDailyMetrics;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface WarehouseDailyMetricsRepository extends MongoRepository<WarehouseDailyMetrics, String> {

    Optional<WarehouseDailyMetrics> findByTenantIdAndWarehouseIdAndMetricDate(
            String tenantId, String warehouseId, LocalDate metricDate);

    List<WarehouseDailyMetrics> findByTenantIdAndWarehouseIdAndMetricDateBetweenOrderByMetricDateAsc(
            String tenantId, String warehouseId, LocalDate startDate, LocalDate endDate);
}
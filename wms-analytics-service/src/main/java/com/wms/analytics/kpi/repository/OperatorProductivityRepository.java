package com.wms.analytics.kpi.repository;

import com.wms.analytics.kpi.model.OperatorProductivityMetric;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface OperatorProductivityRepository extends MongoRepository<OperatorProductivityMetric, String> {

    Optional<OperatorProductivityMetric> findByTenantIdAndWarehouseIdAndMetricDateAndOperatorIdAndFunctionalArea(
            String tenantId, String warehouseId, LocalDate metricDate, String operatorId, String functionalArea);

    List<OperatorProductivityMetric> findByTenantIdAndWarehouseIdAndMetricDateOrderByUnitsProcessedDesc(
            String tenantId, String warehouseId, LocalDate metricDate);

    List<OperatorProductivityMetric> findByTenantIdAndWarehouseIdAndMetricDateAndFunctionalAreaOrderByUnitsProcessedDesc(
            String tenantId, String warehouseId, LocalDate metricDate, String functionalArea);
}
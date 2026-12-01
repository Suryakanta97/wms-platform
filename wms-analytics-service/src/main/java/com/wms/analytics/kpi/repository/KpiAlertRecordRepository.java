package com.wms.analytics.kpi.repository;

import com.wms.analytics.kpi.model.KpiAlertRecord;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface KpiAlertRecordRepository extends MongoRepository<KpiAlertRecord, String> {

    List<KpiAlertRecord> findByTenantIdAndWarehouseIdAndStatusOrderByTriggeredAtDesc(
            String tenantId, String warehouseId, String status);

    List<KpiAlertRecord> findByTenantIdAndWarehouseIdOrderByTriggeredAtDesc(
            String tenantId, String warehouseId);

    Optional<KpiAlertRecord> findByTenantIdAndWarehouseIdAndAlertNumber(
            String tenantId, String warehouseId, String alertNumber);
}
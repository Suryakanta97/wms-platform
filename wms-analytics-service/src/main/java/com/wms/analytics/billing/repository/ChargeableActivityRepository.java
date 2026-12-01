package com.wms.analytics.billing.repository;

import com.wms.analytics.billing.model.ChargeableActivityRecord;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ChargeableActivityRepository extends MongoRepository<ChargeableActivityRecord, String> {

    List<ChargeableActivityRecord> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<ChargeableActivityRecord> findByTenantIdAndWarehouseIdAndBillingStatusAndActivityDateBetween(
            String tenantId, String warehouseId, String billingStatus, LocalDate startDate, LocalDate endDate);

    List<ChargeableActivityRecord> findByTenantIdAndWarehouseIdAndInvoiceNumber(
            String tenantId, String warehouseId, String invoiceNumber);

    Optional<ChargeableActivityRecord> findByTenantIdAndWarehouseIdAndSourceEventKey(
            String tenantId, String warehouseId, String sourceEventKey);
}
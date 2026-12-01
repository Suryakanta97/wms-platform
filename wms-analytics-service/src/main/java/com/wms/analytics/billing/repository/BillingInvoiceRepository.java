package com.wms.analytics.billing.repository;

import com.wms.analytics.billing.model.BillingInvoice;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface BillingInvoiceRepository extends MongoRepository<BillingInvoice, String> {

    List<BillingInvoice> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<BillingInvoice> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<BillingInvoice> findByTenantIdAndWarehouseIdAndInvoiceNumber(
            String tenantId, String warehouseId, String invoiceNumber);
}
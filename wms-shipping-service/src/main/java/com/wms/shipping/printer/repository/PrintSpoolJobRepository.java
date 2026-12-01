package com.wms.shipping.printer.repository;

import com.wms.shipping.printer.model.PrintSpoolJob;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PrintSpoolJobRepository extends MongoRepository<PrintSpoolJob, String> {

    List<PrintSpoolJob> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<PrintSpoolJob> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<PrintSpoolJob> findByTenantIdAndWarehouseIdAndAssignedPrinterCodeAndStatusOrderByQueuedAtAsc(
            String tenantId, String warehouseId, String assignedPrinterCode, String status);

    Optional<PrintSpoolJob> findByTenantIdAndWarehouseIdAndJobNumber(
            String tenantId, String warehouseId, String jobNumber);
}
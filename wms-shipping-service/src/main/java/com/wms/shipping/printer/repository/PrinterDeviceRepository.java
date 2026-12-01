package com.wms.shipping.printer.repository;

import com.wms.shipping.printer.model.PrinterDevice;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PrinterDeviceRepository extends MongoRepository<PrinterDevice, String> {

    List<PrinterDevice> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<PrinterDevice> findByTenantIdAndWarehouseIdAndOperationalStatus(
            String tenantId, String warehouseId, String operationalStatus);

    Optional<PrinterDevice> findByTenantIdAndWarehouseIdAndPrinterCode(
            String tenantId, String warehouseId, String printerCode);
}
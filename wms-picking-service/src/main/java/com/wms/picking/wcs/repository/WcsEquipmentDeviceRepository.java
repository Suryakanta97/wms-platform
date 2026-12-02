package com.wms.picking.wcs.repository;

import com.wms.picking.wcs.model.WcsEquipmentDevice;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface WcsEquipmentDeviceRepository extends MongoRepository<WcsEquipmentDevice, String> {

    List<WcsEquipmentDevice> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<WcsEquipmentDevice> findByTenantIdAndWarehouseIdAndDeviceCategoryAndOperationalStatusAndActiveTrue(
            String tenantId, String warehouseId, String deviceCategory, String operationalStatus);

    Optional<WcsEquipmentDevice> findByTenantIdAndWarehouseIdAndDeviceCode(
            String tenantId, String warehouseId, String deviceCode);
}
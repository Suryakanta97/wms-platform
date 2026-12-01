package com.wms.shipping.edi.repository;

import com.wms.shipping.edi.model.CarrierShipmentTracking;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface CarrierShipmentTrackingRepository extends MongoRepository<CarrierShipmentTracking, String> {

    List<CarrierShipmentTracking> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<CarrierShipmentTracking> findByTenantIdAndWarehouseIdAndShipmentNumber(
            String tenantId, String warehouseId, String shipmentNumber);

    List<CarrierShipmentTracking> findByTenantIdAndWarehouseIdAndCurrentStatus(
            String tenantId, String warehouseId, String currentStatus);

    Optional<CarrierShipmentTracking> findByTenantIdAndWarehouseIdAndTrackingNumber(
            String tenantId, String warehouseId, String trackingNumber);
}
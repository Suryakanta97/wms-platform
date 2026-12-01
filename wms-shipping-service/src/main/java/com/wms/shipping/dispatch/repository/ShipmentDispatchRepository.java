package com.wms.shipping.dispatch.repository;

import com.wms.shipping.dispatch.model.ShipmentDispatch;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface ShipmentDispatchRepository extends MongoRepository<ShipmentDispatch, String> {

    List<ShipmentDispatch> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<ShipmentDispatch> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<ShipmentDispatch> findByTenantIdAndWarehouseIdAndShipmentNumber(
            String tenantId, String warehouseId, String shipmentNumber);

    Optional<ShipmentDispatch> findFirstByTenantIdAndWarehouseIdAndLoadNumberAndStatusInOrderByCreatedAtDesc(
            String tenantId, String warehouseId, String loadNumber, List<String> activeStatuses);
}
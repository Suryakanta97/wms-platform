package com.wms.shipping.load.repository;

import com.wms.shipping.load.model.TruckLoad;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface TruckLoadRepository extends MongoRepository<TruckLoad, String> {

    List<TruckLoad> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<TruckLoad> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<TruckLoad> findByTenantIdAndWarehouseIdAndLoadNumber(
            String tenantId, String warehouseId, String loadNumber);

    /**
     * Prevents assigning two active outbound trucks to the same physical dock door in a shared 3PL warehouse.
     */
    Optional<TruckLoad> findFirstByWarehouseIdAndOutboundDockDoorCodeAndStatusIn(
            String warehouseId, String outboundDockDoorCode, List<String> activeDockStatuses);
}
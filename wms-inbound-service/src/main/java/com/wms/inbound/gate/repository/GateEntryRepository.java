package com.wms.inbound.gate.repository;

import com.wms.inbound.gate.model.GateEntry;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface GateEntryRepository extends MongoRepository<GateEntry, String> {

    List<GateEntry> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<GateEntry> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<GateEntry> findByTenantIdAndWarehouseIdAndGateEntryNumber(
            String tenantId, String warehouseId, String gateEntryNumber);

    /**
     * Prevents the same physical truck from being checked in twice simultaneously inside the same warehouse.
     */
    Optional<GateEntry> findFirstByWarehouseIdAndVehicleNumberAndStatusIn(
            String warehouseId, String vehicleNumber, List<String> activeStatuses);
}
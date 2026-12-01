package com.wms.picking.packing.repository;

import com.wms.picking.packing.model.PackOrderSession;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PackOrderSessionRepository extends MongoRepository<PackOrderSession, String> {

    List<PackOrderSession> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<PackOrderSession> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<PackOrderSession> findByTenantIdAndWarehouseIdAndPackStationCodeAndStatusIn(
            String tenantId, String warehouseId, String packStationCode, List<String> statuses);

    Optional<PackOrderSession> findByTenantIdAndWarehouseIdAndSessionNumber(
            String tenantId, String warehouseId, String sessionNumber);

    Optional<PackOrderSession> findFirstByTenantIdAndWarehouseIdAndOrderNumberAndStatusInOrderByCreatedAtDesc(
            String tenantId, String warehouseId, String orderNumber, List<String> statuses);
}
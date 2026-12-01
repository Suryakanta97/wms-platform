package com.wms.picking.sorting.repository;

import com.wms.picking.sorting.model.SortSession;
import io.lettuce.core.Value;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface SortSessionRepository extends MongoRepository<SortSession, String> {

    List<SortSession> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<SortSession> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<SortSession> findByTenantIdAndWarehouseIdAndSessionNumber(
            String tenantId, String warehouseId, String sessionNumber);

    Optional<SortSession> findFirstByTenantIdAndWarehouseIdAndWaveNumberAndStatusIn(
            String tenantId, String warehouseId, String waveNumber, List<String> activeStatuses);

    Optional<SortSession> findByTenantIdAndWarehouseIdAndWaveNumber(String tenantId, String warehouseId, String waveNumber);
}
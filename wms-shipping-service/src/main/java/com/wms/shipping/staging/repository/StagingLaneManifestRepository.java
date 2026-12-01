package com.wms.shipping.staging.repository;

import com.wms.shipping.staging.model.StagingLaneManifest;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface StagingLaneManifestRepository extends MongoRepository<StagingLaneManifest, String> {

    List<StagingLaneManifest> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<StagingLaneManifest> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<StagingLaneManifest> findByTenantIdAndWarehouseIdAndStagingLocationCodeAndStatusIn(
            String tenantId, String warehouseId, String stagingLocationCode, List<String> activeStatuses);

    List<StagingLaneManifest> findByTenantIdAndWarehouseIdAndDockDoorCodeAndStatusIn(
            String tenantId, String warehouseId, String dockDoorCode, List<String> activeStatuses);

    Optional<StagingLaneManifest> findByTenantIdAndWarehouseIdAndStagingNumber(
            String tenantId, String warehouseId, String stagingNumber);

    Optional<StagingLaneManifest> findFirstByTenantIdAndWarehouseIdAndStagingLocationCodeAndStatusInOrderByCreatedAtDesc(
            String tenantId, String warehouseId, String stagingLocationCode, List<String> activeStatuses);
}
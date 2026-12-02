package com.wms.picking.wcs.repository;

import com.wms.picking.wcs.model.WcsRobotMission;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface WcsRobotMissionRepository extends MongoRepository<WcsRobotMission, String> {

    List<WcsRobotMission> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<WcsRobotMission> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<WcsRobotMission> findByTenantIdAndWarehouseIdAndMissionNumber(
            String tenantId, String warehouseId, String missionNumber);
}
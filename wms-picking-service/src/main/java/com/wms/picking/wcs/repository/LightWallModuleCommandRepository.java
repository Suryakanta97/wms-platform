package com.wms.picking.wcs.repository;

import com.wms.picking.wcs.model.LightWallModuleCommand;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface LightWallModuleCommandRepository extends MongoRepository<LightWallModuleCommand, String> {

    List<LightWallModuleCommand> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<LightWallModuleCommand> findByTenantIdAndWarehouseIdAndWallControllerCodeAndStatus(
            String tenantId, String warehouseId, String wallControllerCode, String status);

    Optional<LightWallModuleCommand> findByTenantIdAndWarehouseIdAndCommandNumber(
            String tenantId, String warehouseId, String commandNumber);
}
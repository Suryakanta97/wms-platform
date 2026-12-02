package com.wms.picking.wcs.repository;

import com.wms.picking.wcs.model.ConveyorDiverterLog;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface ConveyorDiverterLogRepository extends MongoRepository<ConveyorDiverterLog, String> {

    List<ConveyorDiverterLog> findByTenantIdAndWarehouseIdOrderByScannedAtDesc(
            String tenantId, String warehouseId);
}
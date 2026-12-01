package com.wms.shipping.printer.repository;

import com.wms.shipping.printer.model.WorkstationDeviceRoute;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface WorkstationDeviceRouteRepository extends MongoRepository<WorkstationDeviceRoute, String> {

    List<WorkstationDeviceRoute> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    Optional<WorkstationDeviceRoute> findByTenantIdAndWarehouseIdAndStationCodeAndLabelType(
            String tenantId, String warehouseId, String stationCode, String labelType);
}
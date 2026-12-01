package com.wms.analytics.labor.repository;

import com.wms.analytics.labor.model.EngineeredLaborStandard;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface EngineeredLaborStandardRepository extends MongoRepository<EngineeredLaborStandard, String> {

    List<EngineeredLaborStandard> findByTenantIdAndWarehouseIdAndActiveTrue(String tenantId, String warehouseId);

    List<EngineeredLaborStandard> findByTenantIdAndWarehouseIdAndFunctionalAreaAndActiveTrue(
            String tenantId, String warehouseId, String functionalArea);

    Optional<EngineeredLaborStandard> findByTenantIdAndWarehouseIdAndFunctionalAreaAndEquipmentType(
            String tenantId, String warehouseId, String functionalArea, String equipmentType);
}
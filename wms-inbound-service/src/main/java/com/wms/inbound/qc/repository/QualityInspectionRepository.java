package com.wms.inbound.qc.repository;

import com.wms.inbound.qc.model.QualityInspection;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface QualityInspectionRepository extends MongoRepository<QualityInspection, String> {

    List<QualityInspection> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<QualityInspection> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<QualityInspection> findByTenantIdAndWarehouseIdAndGrnNumber(
            String tenantId, String warehouseId, String grnNumber);

    Optional<QualityInspection> findByTenantIdAndWarehouseIdAndInspectionNumber(
            String tenantId, String warehouseId, String inspectionNumber);

    Optional<QualityInspection> findFirstByTenantIdAndWarehouseIdAndLpnAndStatusIn(
            String tenantId, String warehouseId, String lpn, List<String> activeStatuses);
}
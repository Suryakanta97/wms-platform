package com.wms.picking.pickslip.repository;

import com.wms.picking.pickslip.model.PickSlipDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PickSlipRepository extends MongoRepository<PickSlipDocument, String> {

    List<PickSlipDocument> findByTenantIdAndWarehouseIdOrderByGeneratedAtDesc(String tenantId, String warehouseId);

    List<PickSlipDocument> findByTenantIdAndWarehouseIdAndStatusOrderByGeneratedAtDesc(
            String tenantId, String warehouseId, String status);

    Optional<PickSlipDocument> findByTenantIdAndWarehouseIdAndPickSlipNumber(
            String tenantId, String warehouseId, String pickSlipNumber);
}
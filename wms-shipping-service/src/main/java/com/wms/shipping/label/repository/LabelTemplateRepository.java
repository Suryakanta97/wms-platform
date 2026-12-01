package com.wms.shipping.label.repository;

import com.wms.shipping.label.model.LabelTemplate;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface LabelTemplateRepository extends MongoRepository<LabelTemplate, String> {

    List<LabelTemplate> findByTenantIdAndWarehouseIdAndActiveTrue(String tenantId, String warehouseId);

    List<LabelTemplate> findByTenantIdAndWarehouseIdAndLabelTypeAndActiveTrue(
            String tenantId, String warehouseId, String labelType);

    Optional<LabelTemplate> findByTenantIdAndWarehouseIdAndTemplateCode(
            String tenantId, String warehouseId, String templateCode);
}
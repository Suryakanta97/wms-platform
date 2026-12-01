package com.wms.shipping.label.repository;

import com.wms.shipping.label.model.ShippingLabel;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface ShippingLabelRepository extends MongoRepository<ShippingLabel, String> {

    List<ShippingLabel> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<ShippingLabel> findByTenantIdAndWarehouseIdAndOrderNumber(
            String tenantId, String warehouseId, String orderNumber);

    List<ShippingLabel> findByTenantIdAndWarehouseIdAndTargetLpn(
            String tenantId, String warehouseId, String targetLpn);

    List<ShippingLabel> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<ShippingLabel> findByTenantIdAndWarehouseIdAndLabelNumber(
            String tenantId, String warehouseId, String labelNumber);
}
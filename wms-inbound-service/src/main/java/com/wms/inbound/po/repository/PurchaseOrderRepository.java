package com.wms.inbound.po.repository;

import com.wms.inbound.po.model.PurchaseOrder;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PurchaseOrderRepository extends MongoRepository<PurchaseOrder, String> {

    List<PurchaseOrder> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<PurchaseOrder> findByTenantIdAndWarehouseIdAndStatus(String tenantId, String warehouseId, String status);

    Optional<PurchaseOrder> findByTenantIdAndWarehouseIdAndPoNumber(
            String tenantId, String warehouseId, String poNumber);
}
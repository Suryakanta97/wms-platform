package com.wms.inbound.knitting.repository;

import com.wms.inbound.knitting.model.KnittingOrder;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface KnittingOrderRepository extends MongoRepository<KnittingOrder, String> {

    List<KnittingOrder> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<KnittingOrder> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<KnittingOrder> findByTenantIdAndWarehouseIdAndKnittingOrderNumber(
            String tenantId, String warehouseId, String knittingOrderNumber);
}
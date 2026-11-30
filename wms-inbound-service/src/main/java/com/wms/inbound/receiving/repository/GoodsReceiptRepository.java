package com.wms.inbound.receiving.repository;

import com.wms.inbound.receiving.model.GoodsReceipt;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface GoodsReceiptRepository extends MongoRepository<GoodsReceipt, String> {

    List<GoodsReceipt> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<GoodsReceipt> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<GoodsReceipt> findByTenantIdAndWarehouseIdAndAsnNumber(
            String tenantId, String warehouseId, String asnNumber);

    List<GoodsReceipt> findByTenantIdAndWarehouseIdAndPoNumber(
            String tenantId, String warehouseId, String poNumber);

    Optional<GoodsReceipt> findByTenantIdAndWarehouseIdAndGrnNumber(
            String tenantId, String warehouseId, String grnNumber);
}
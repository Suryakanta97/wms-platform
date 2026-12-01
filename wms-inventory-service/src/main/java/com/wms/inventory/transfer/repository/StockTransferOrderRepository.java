package com.wms.inventory.transfer.repository;

import com.wms.inventory.transfer.model.StockTransferOrder;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface StockTransferOrderRepository extends MongoRepository<StockTransferOrder, String> {

    List<StockTransferOrder> findByTenantIdAndSourceWarehouseId(String tenantId, String sourceWarehouseId);

    List<StockTransferOrder> findByTenantIdAndDestinationWarehouseId(String tenantId, String destinationWarehouseId);

    List<StockTransferOrder> findByTenantIdAndSourceWarehouseIdAndStatus(
            String tenantId, String sourceWarehouseId, String status);

    List<StockTransferOrder> findByTenantIdAndDestinationWarehouseIdAndStatus(
            String tenantId, String destinationWarehouseId, String status);

    Optional<StockTransferOrder> findByTenantIdAndTransferNumber(String tenantId, String transferNumber);
}
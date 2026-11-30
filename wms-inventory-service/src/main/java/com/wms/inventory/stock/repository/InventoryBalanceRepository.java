package com.wms.inventory.stock.repository;

import com.wms.inventory.stock.model.InventoryBalance;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface InventoryBalanceRepository extends MongoRepository<InventoryBalance, String> {

    List<InventoryBalance> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<InventoryBalance> findByTenantIdAndWarehouseIdAndSkuCode(
            String tenantId, String warehouseId, String skuCode);

    List<InventoryBalance> findByTenantIdAndWarehouseIdAndLocationCode(
            String tenantId, String warehouseId, String locationCode);

    List<InventoryBalance> findByTenantIdAndWarehouseIdAndLpn(
            String tenantId, String warehouseId, String lpn);

    Optional<InventoryBalance> findByTenantIdAndWarehouseIdAndLocationCodeAndLpnAndSkuCodeAndLotNumber(
            String tenantId, String warehouseId, String locationCode, String lpn, String skuCode, String lotNumber);

    /**
     * FEFO (First-Expired, First-Out) candidate query for Module 13 Allocation & Module 11 Replenishment.
     */
    List<InventoryBalance> findByTenantIdAndWarehouseIdAndSkuCodeAndAvailableQtyGreaterThanOrderByExpiryDateAscCreatedAtAsc(
            String tenantId, String warehouseId, String skuCode, Double minQty);

    /**
     * FIFO (First-In, First-Out) candidate query for non-expiring SKUs.
     */
    List<InventoryBalance> findByTenantIdAndWarehouseIdAndSkuCodeAndAvailableQtyGreaterThanOrderByCreatedAtAsc(
            String tenantId, String warehouseId, String skuCode, Double minQty);
}
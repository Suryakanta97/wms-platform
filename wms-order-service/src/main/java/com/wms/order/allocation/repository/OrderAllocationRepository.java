package com.wms.order.allocation.repository;

import com.wms.order.allocation.model.OrderAllocation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface OrderAllocationRepository extends MongoRepository<OrderAllocation, String> {

    List<OrderAllocation> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<OrderAllocation> findByTenantIdAndWarehouseIdAndOrderNumber(
            String tenantId, String warehouseId, String orderNumber);

    List<OrderAllocation> findByTenantIdAndWarehouseIdAndOrderNumberAndStatus(
            String tenantId, String warehouseId, String orderNumber, String status);

    List<OrderAllocation> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    Optional<OrderAllocation> findByTenantIdAndWarehouseIdAndAllocationNumber(
            String tenantId, String warehouseId, String allocationNumber);
}
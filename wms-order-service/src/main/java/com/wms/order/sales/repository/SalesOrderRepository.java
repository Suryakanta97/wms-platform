package com.wms.order.sales.repository;

import com.wms.order.sales.model.SalesOrder;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface SalesOrderRepository extends MongoRepository<SalesOrder, String> {

    List<SalesOrder> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<SalesOrder> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<SalesOrder> findByTenantIdAndWarehouseIdAndStatusInOrderBySlaCutoffAtAscCreatedAtAsc(
            String tenantId, String warehouseId, List<String> statuses);

    List<SalesOrder> findByTenantIdAndWarehouseIdAndWaveId(
            String tenantId, String warehouseId, String waveId);

    List<SalesOrder> findByTenantIdAndWarehouseIdAndCustomerCode(
            String tenantId, String warehouseId, String customerCode);

    Optional<SalesOrder> findByTenantIdAndWarehouseIdAndOrderNumber(
            String tenantId, String warehouseId, String orderNumber);
}
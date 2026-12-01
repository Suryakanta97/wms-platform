package com.wms.inbound.returns.repository;

import com.wms.inbound.returns.model.ReturnAuthorization;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface ReturnAuthorizationRepository extends MongoRepository<ReturnAuthorization, String> {

    List<ReturnAuthorization> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    List<ReturnAuthorization> findByTenantIdAndWarehouseIdAndStatus(
            String tenantId, String warehouseId, String status);

    List<ReturnAuthorization> findByTenantIdAndWarehouseIdAndCustomerCode(
            String tenantId, String warehouseId, String customerCode);

    List<ReturnAuthorization> findByTenantIdAndWarehouseIdAndOriginalOrderNumber(
            String tenantId, String warehouseId, String originalOrderNumber);

    Optional<ReturnAuthorization> findByTenantIdAndWarehouseIdAndRmaNumber(
            String tenantId, String warehouseId, String rmaNumber);
}
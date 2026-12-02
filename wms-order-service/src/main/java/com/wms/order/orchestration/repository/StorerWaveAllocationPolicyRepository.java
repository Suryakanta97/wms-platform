package com.wms.order.orchestration.repository;

import com.wms.order.orchestration.model.StorerWaveAllocationPolicy;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface StorerWaveAllocationPolicyRepository extends MongoRepository<StorerWaveAllocationPolicy, String> {

    List<StorerWaveAllocationPolicy> findByTenantIdAndWarehouseId(String tenantId, String warehouseId);

    Optional<StorerWaveAllocationPolicy> findByTenantIdAndWarehouseIdAndOwnerCustomerCodeAndSkuCode(
            String tenantId, String warehouseId, String ownerCustomerCode, String skuCode);
}
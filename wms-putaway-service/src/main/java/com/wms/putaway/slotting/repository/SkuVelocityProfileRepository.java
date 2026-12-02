package com.wms.putaway.slotting.repository;

import com.wms.putaway.slotting.model.SkuVelocityProfile;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface SkuVelocityProfileRepository extends MongoRepository<SkuVelocityProfile, String> {

    List<SkuVelocityProfile> findByTenantIdAndWarehouseIdOrderByRollingPickHitsDesc(
            String tenantId, String warehouseId);

    List<SkuVelocityProfile> findByTenantIdAndWarehouseIdAndAbcVelocityClassOrderByRollingPickHitsDesc(
            String tenantId, String warehouseId, String abcVelocityClass);

    Optional<SkuVelocityProfile> findByTenantIdAndWarehouseIdAndSkuCode(
            String tenantId, String warehouseId, String skuCode);
}
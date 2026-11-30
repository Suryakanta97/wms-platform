package com.wms.catalog.repository;

import com.wms.catalog.model.SkuItem;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface SkuItemRepository extends MongoRepository<SkuItem, String> {
    List<SkuItem> findByTenantId(String tenantId);
    Optional<SkuItem> findByTenantIdAndSkuCode(String tenantId, String skuCode);
}
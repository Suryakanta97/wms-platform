package com.wms.catalog.service;

import com.wms.common.tenant.TenantContext;
import com.wms.catalog.model.SkuItem;
import com.wms.catalog.repository.SkuItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SkuItemService {
    private final SkuItemRepository repository;

    public SkuItem create(SkuItem entity) {
        entity.setTenantId(TenantContext.getTenantId());
        entity.setWarehouseId(TenantContext.getWarehouseId());
        return repository.save(entity);
    }

    public List<SkuItem> findAllForCurrentTenant() {
        return repository.findByTenantId(TenantContext.getTenantId());
    }
}

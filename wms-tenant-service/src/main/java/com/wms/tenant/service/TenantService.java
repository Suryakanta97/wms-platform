package com.wms.tenant.service;

import com.wms.common.tenant.TenantContext;
import com.wms.tenant.model.Tenant;
import com.wms.tenant.repository.TenantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TenantService {
    private final TenantRepository repository;

    public Tenant create(Tenant entity) {
        entity.setTenantId(TenantContext.getTenantId());
        entity.setWarehouseId(TenantContext.getWarehouseId());
        return repository.save(entity);
    }

    public List<Tenant> findAllForCurrentTenant() {
        return repository.findByTenantId(TenantContext.getTenantId());
    }
}

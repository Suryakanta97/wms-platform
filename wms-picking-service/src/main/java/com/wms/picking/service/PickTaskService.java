package com.wms.picking.service;

import com.wms.common.tenant.TenantContext;
import com.wms.picking.model.PickTask;
import com.wms.picking.repository.PickTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PickTaskService {
    private final PickTaskRepository repository;

    public PickTask create(PickTask entity) {
        entity.setTenantId(TenantContext.getTenantId());
        entity.setWarehouseId(TenantContext.getWarehouseId());
        return repository.save(entity);
    }

    public List<PickTask> findAllForCurrentTenant() {
        return repository.findByTenantId(TenantContext.getTenantId());
    }
}

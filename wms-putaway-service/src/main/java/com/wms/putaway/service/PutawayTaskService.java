package com.wms.putaway.service;

import com.wms.common.tenant.TenantContext;
import com.wms.putaway.model.PutawayTask;
import com.wms.putaway.repository.PutawayTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PutawayTaskService {
    private final PutawayTaskRepository repository;

    public PutawayTask create(PutawayTask entity) {
        entity.setTenantId(TenantContext.getTenantId());
        entity.setWarehouseId(TenantContext.getWarehouseId());
        return repository.save(entity);
    }

    public List<PutawayTask> findAllForCurrentTenant() {
        return repository.findByTenantId(TenantContext.getTenantId());
    }
}

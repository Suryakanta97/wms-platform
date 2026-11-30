package com.wms.analytics.service;

import com.wms.common.tenant.TenantContext;
import com.wms.analytics.model.BillingActivity;
import com.wms.analytics.repository.BillingActivityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BillingActivityService {
    private final BillingActivityRepository repository;

    public BillingActivity create(BillingActivity entity) {
        entity.setTenantId(TenantContext.getTenantId());
        entity.setWarehouseId(TenantContext.getWarehouseId());
        return repository.save(entity);
    }

    public List<BillingActivity> findAllForCurrentTenant() {
        return repository.findByTenantId(TenantContext.getTenantId());
    }
}

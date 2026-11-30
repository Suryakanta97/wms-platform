package com.wms.tenant.service;

import com.wms.common.tenant.TenantContext;
import com.wms.tenant.model.Warehouse;
import com.wms.tenant.repository.WarehouseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class WarehouseService {

    private final WarehouseRepository warehouseRepository;

    public Warehouse createWarehouse(Warehouse warehouse) {
        String tenantId = TenantContext.getTenantId();
        warehouseRepository.findByTenantIdAndWarehouseCode(tenantId, warehouse.getWarehouseCode())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Warehouse already exists: " + warehouse.getWarehouseCode());
                });
        warehouse.setTenantId(tenantId);
        return warehouseRepository.save(warehouse);
    }

    public List<Warehouse> getAllWarehouses() {
        return warehouseRepository.findByTenantId(TenantContext.getTenantId());
    }
}
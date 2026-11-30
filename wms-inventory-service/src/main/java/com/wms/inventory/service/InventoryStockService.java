package com.wms.inventory.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inventory.model.InventoryStock;
import com.wms.inventory.repository.InventoryStockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class InventoryStockService {
    private final InventoryStockRepository repository;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public InventoryStock create(InventoryStock entity) {
        String tenantId = TenantContext.getTenantId();
        entity.setTenantId(tenantId);
        entity.setWarehouseId(TenantContext.getWarehouseId());
        InventoryStock saved = repository.save(entity);

        outboxPublisher.recordEvent(
                tenantId, "InventoryStock", saved.getId(), "INVENTORY_MOVED", "wms.inventory.movements",
                Map.of("entityId", saved.getId(), "tenantId", tenantId)
        );
        return saved;
    }

    public List<InventoryStock> findAllForCurrentTenant() {
        return repository.findByTenantId(TenantContext.getTenantId());
    }
}

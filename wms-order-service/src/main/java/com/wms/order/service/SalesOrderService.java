package com.wms.order.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.order.model.SalesOrder;
import com.wms.order.repository.SalesOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SalesOrderService {
    private final SalesOrderRepository repository;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public SalesOrder create(SalesOrder entity) {
        String tenantId = TenantContext.getTenantId();
        entity.setTenantId(tenantId);
        entity.setWarehouseId(TenantContext.getWarehouseId());
        SalesOrder saved = repository.save(entity);

        outboxPublisher.recordEvent(
                tenantId, "SalesOrder", saved.getId(), "ORDER_ALLOCATED", "wms.outbound.orders",
                Map.of("entityId", saved.getId(), "tenantId", tenantId)
        );
        return saved;
    }

    public List<SalesOrder> findAllForCurrentTenant() {
        return repository.findByTenantId(TenantContext.getTenantId());
    }
}

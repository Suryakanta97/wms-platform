package com.wms.shipping.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.model.Shipment;
import com.wms.shipping.repository.ShipmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ShipmentService {
    private final ShipmentRepository repository;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public Shipment create(Shipment entity) {
        String tenantId = TenantContext.getTenantId();
        entity.setTenantId(tenantId);
        entity.setWarehouseId(TenantContext.getWarehouseId());
        Shipment saved = repository.save(entity);

        outboxPublisher.recordEvent(
                tenantId, "Shipment", saved.getId(), "SHIPMENT_DISPATCHED", "wms.outbound.orders",
                Map.of("entityId", saved.getId(), "tenantId", tenantId)
        );
        return saved;
    }

    public List<Shipment> findAllForCurrentTenant() {
        return repository.findByTenantId(TenantContext.getTenantId());
    }
}

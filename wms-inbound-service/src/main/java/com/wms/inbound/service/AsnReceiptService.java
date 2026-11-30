package com.wms.inbound.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.inbound.model.AsnReceipt;
import com.wms.inbound.repository.AsnReceiptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AsnReceiptService {
    private final AsnReceiptRepository repository;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public AsnReceipt create(AsnReceipt entity) {
        String tenantId = TenantContext.getTenantId();
        entity.setTenantId(tenantId);
        entity.setWarehouseId(TenantContext.getWarehouseId());
        AsnReceipt saved = repository.save(entity);

        outboxPublisher.recordEvent(
                tenantId, "AsnReceipt", saved.getId(), "ITEM_RECEIVED", "wms.inbound.events",
                Map.of("entityId", saved.getId(), "tenantId", tenantId)
        );
        return saved;
    }

    public List<AsnReceipt> findAllForCurrentTenant() {
        return repository.findByTenantId(TenantContext.getTenantId());
    }
}

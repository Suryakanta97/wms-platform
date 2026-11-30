package com.wms.rules.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.rules.model.TenantRule;
import com.wms.rules.repository.TenantRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class TenantRuleService {
    private final TenantRuleRepository repository;
    private final OutboxPublisher outboxPublisher;

    @Transactional
    public TenantRule create(TenantRule entity) {
        String tenantId = TenantContext.getTenantId();
        entity.setTenantId(tenantId);
        entity.setWarehouseId(TenantContext.getWarehouseId());
        TenantRule saved = repository.save(entity);

        outboxPublisher.recordEvent(
                tenantId, "TenantRule", saved.getId(), "RULE_UPDATED", "wms.rules.updates",
                Map.of("entityId", saved.getId(), "tenantId", tenantId)
        );
        return saved;
    }

    public List<TenantRule> findAllForCurrentTenant() {
        return repository.findByTenantId(TenantContext.getTenantId());
    }
}

package com.wms.rules.messaging;

import com.wms.rules.service.TenantDroolsEngineService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class RuleCacheInvalidationListener {

    private final TenantDroolsEngineService droolsEngineService;

    @KafkaListener(topics = "wms.rules.updates", groupId = "wms-rules-cache-${random.uuid}")
    public void onRuleUpdated(@Header(name = "tenantId", required = false) String tenantId) {
        if (tenantId != null && !tenantId.isBlank()) {
            droolsEngineService.evictTenantCache(tenantId);
        }
    }
}
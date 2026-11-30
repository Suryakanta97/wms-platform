package com.wms.inventory.messaging;

import com.wms.common.idempotency.IdempotencyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryEventConsumer {

    private final IdempotencyService idempotencyService;

    @KafkaListener(topics = {"wms.inbound.events", "wms.outbound.orders"}, groupId = "wms-inventory-group")
    public void onInventoryEvent(@Payload String payload,
                                 @Header(name = "eventId", required = false) String eventId,
                                 @Header(name = "tenantId", required = false) String tenantId) {
        String safeTenant = tenantId != null ? tenantId : "default";
        String safeEvent = eventId != null ? eventId : String.valueOf(payload.hashCode());

        if (!idempotencyService.tryAcquireEvent(safeTenant, safeEvent)) {
            log.info("Duplicate event skipped for tenant={} eventId={}", safeTenant, safeEvent);
            return;
        }

        boolean locked = idempotencyService.acquireLock(safeTenant, "stock-allocation", Duration.ofSeconds(10));
        try {
            if (locked) {
                log.info("Processing stock movement for tenant={} eventId={} payload={}", safeTenant, safeEvent, payload);
            }
        } finally {
            if (locked) {
                idempotencyService.releaseLock(safeTenant, "stock-allocation");
            }
        }
    }
}

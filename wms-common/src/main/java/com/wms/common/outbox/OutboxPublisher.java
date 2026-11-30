package com.wms.common.outbox;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    private final OutboxEventRepository outboxEventRepository;

    public OutboxEvent recordEvent(String tenantId,
                                   String aggregateType,
                                   String aggregateId,
                                   String eventType,
                                   String topic,
                                   Map<String, Object> payload) {
        OutboxEvent event = OutboxEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .tenantId(tenantId)
                .aggregateType(aggregateType)
                .aggregateId(aggregateId)
                .eventType(eventType)
                .topic(topic)
                .payload(payload)
                .createdAt(Instant.now())
                .build();
        return outboxEventRepository.save(event);
    }
}

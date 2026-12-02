package com.wms.analytics.ops.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.analytics.ops.service.PlatformResilienceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class DeadLetterQueueConsumer {

    private final PlatformResilienceService resilienceService;
    private final ObjectMapper objectMapper;

    @SuppressWarnings("unchecked")
    @KafkaListener(topics = "wms.dlq.errors", groupId = "wms-platform-dlq-archiver-group")
    public void onDeadLetterMessage(ConsumerRecord<String, String> record) {
        try {
            String rawPayload = record.value() != null ? record.value() : "{}";
            Map<String, String> headers = new LinkedHashMap<>();
            for (Header h : record.headers()) {
                if (h.value() != null) {
                    headers.put(h.key(), new String(h.value(), StandardCharsets.UTF_8));
                }
            }

            String originalTopic = headers.getOrDefault("x-original-topic",
                    headers.getOrDefault("__connect.errors.topic", "wms.unknown.topic"));
            Integer origPart = parseIntSafe(headers.get("x-original-partition"));
            Long origOffset = parseLongSafe(headers.get("x-original-offset"));
            String exceptionClass = headers.getOrDefault("x-exception-class",
                    headers.getOrDefault("__connect.errors.exception.class.name", "RuntimeException"));
            String failureReason = headers.getOrDefault("x-exception-message",
                    headers.getOrDefault("__connect.errors.exception.message", "Routed to DLQ"));

            String eventId = headers.get("eventId");
            String tenantId = headers.get("tenantId");
            String eventType = headers.get("eventType");

            try {
                Map<String, Object> parsed = objectMapper.readValue(rawPayload, Map.class);
                if (tenantId == null && parsed.get("tenantId") != null) {
                    tenantId = String.valueOf(parsed.get("tenantId"));
                }
                if (eventType == null && parsed.get("eventType") != null) {
                    eventType = String.valueOf(parsed.get("eventType"));
                }
            } catch (Exception ignored) {
            }

            Map<String, Object> headerSnapshot = new LinkedHashMap<>(headers);
            resilienceService.archiveDlqMessage(
                    originalTopic, origPart, origOffset, eventId, tenantId, eventType,
                    record.key(), rawPayload, exceptionClass, failureReason, headerSnapshot
            );
        } catch (Exception ex) {
            log.error("Failed archiving DLQ record: {}", ex.getMessage(), ex);
        }
    }

    private Integer parseIntSafe(String val) {
        if (val == null) return null;
        try {
            return Integer.parseInt(val);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Long parseLongSafe(String val) {
        if (val == null) return null;
        try {
            return Long.parseLong(val);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
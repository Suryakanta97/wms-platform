package com.wms.analytics.ops.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.analytics.ops.dto.PlatformHealthMatrixDto;
import com.wms.analytics.ops.dto.PlatformHealthMatrixDto.ServiceNodeHealth;
import com.wms.analytics.ops.model.DeadLetterQueueRecord;
import com.wms.analytics.ops.repository.DeadLetterQueueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PlatformResilienceService {

    private final DeadLetterQueueRepository dlqRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${wms.services.gateway-url:http://localhost:8080}")
    private String gatewayUrl;
    @Value("${wms.services.tenant-url:http://localhost:8081}")
    private String tenantUrl;
    @Value("${wms.services.rules-url:http://localhost:8082}")
    private String rulesUrl;
    @Value("${wms.services.catalog-url:http://localhost:8083}")
    private String catalogUrl;
    @Value("${wms.services.inbound-url:http://localhost:8084}")
    private String inboundUrl;
    @Value("${wms.services.inventory-url:http://localhost:8085}")
    private String inventoryUrl;
    @Value("${wms.services.putaway-url:http://localhost:8086}")
    private String putawayUrl;
    @Value("${wms.services.order-url:http://localhost:8087}")
    private String orderUrl;
    @Value("${wms.services.picking-url:http://localhost:8088}")
    private String pickingUrl;
    @Value("${wms.services.shipping-url:http://localhost:8089}")
    private String shippingUrl;
    @Value("${wms.services.analytics-url:http://localhost:8090}")
    private String analyticsUrl;

    // --- Live 11-Node Microservice Health & Latency Matrix ---

    public PlatformHealthMatrixDto checkPlatformHealthMatrix() {
        Map<String, ServiceEndpoint> targets = new LinkedHashMap<>();
        targets.put("wms-api-gateway", new ServiceEndpoint(8080, gatewayUrl));
        targets.put("wms-tenant-service", new ServiceEndpoint(8081, tenantUrl));
        targets.put("wms-rules-service", new ServiceEndpoint(8082, rulesUrl));
        targets.put("wms-catalog-service", new ServiceEndpoint(8083, catalogUrl));
        targets.put("wms-inbound-service", new ServiceEndpoint(8084, inboundUrl));
        targets.put("wms-inventory-service", new ServiceEndpoint(8085, inventoryUrl));
        targets.put("wms-putaway-service", new ServiceEndpoint(8086, putawayUrl));
        targets.put("wms-order-service", new ServiceEndpoint(8087, orderUrl));
        targets.put("wms-picking-service", new ServiceEndpoint(8088, pickingUrl));
        targets.put("wms-shipping-service", new ServiceEndpoint(8089, shippingUrl));
        targets.put("wms-analytics-service", new ServiceEndpoint(8090, analyticsUrl));

        List<ServiceNodeHealth> results = new ArrayList<>();
        int upCount = 0;

        for (Map.Entry<String, ServiceEndpoint> entry : targets.entrySet()) {
            ServiceNodeHealth node = probeService(entry.getKey(), entry.getValue().port, entry.getValue().baseUrl);
            if ("UP".equals(node.getStatus())) {
                upCount++;
            }
            results.add(node);
        }

        long pendingDlq = dlqRepository.countByStatus("PENDING_REVIEW");
        String overall = (upCount == results.size() && pendingDlq == 0L)
                ? "HEALTHY"
                : (upCount >= 8 ? "DEGRADED" : "CRITICAL");

        return PlatformHealthMatrixDto.builder()
                .platformName("WMS Enterprise Microservices Platform (Modules 1-40)")
                .overallStatus(overall)
                .checkedAt(Instant.now())
                .totalServicesChecked(results.size())
                .healthyServicesCount(upCount)
                .pendingDlqMessagesCount(pendingDlq)
                .services(results)
                .build();
    }

    // --- Dead-Letter Queue (DLQ) Archival, Inspection & Replay ---

    @Transactional
    public DeadLetterQueueRecord archiveDlqMessage(
            String originalTopic,
            Integer originalPartition,
            Long originalOffset,
            String originalEventId,
            String tenantId,
            String eventType,
            String messageKey,
            String rawPayload,
            String exceptionClass,
            String failureReason,
            Map<String, Object> headersSnapshot) {

        DeadLetterQueueRecord rec = new DeadLetterQueueRecord();
        rec.setDlqRecordNumber("DLQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        rec.setTenantId(tenantId != null && !tenantId.isBlank() ? tenantId : "UNKNOWN_TENANT");
        rec.setWarehouseId("ALL");
        rec.setOriginalTopic(originalTopic != null && !originalTopic.isBlank() ? originalTopic : "wms.inbound.events");
        rec.setOriginalPartition(originalPartition);
        rec.setOriginalOffset(originalOffset);
        rec.setOriginalEventId(originalEventId);
        rec.setEventType(eventType);
        rec.setMessageKey(messageKey);
        rec.setRawPayload(rawPayload);
        rec.setExceptionClass(exceptionClass);
        rec.setFailureReason(failureReason);
        rec.setFailedAt(Instant.now());
        rec.setReplayCount(0);
        rec.setStatus("PENDING_REVIEW");
        rec.setHeadersSnapshot(headersSnapshot);

        return dlqRepository.save(rec);
    }

    @Transactional
    public DeadLetterQueueRecord replayDlqMessage(
            String dlqRecordNumber, String patchedPayloadJson, String overrideTopic, String operatorId) {

        DeadLetterQueueRecord rec = getByDlqNumber(dlqRecordNumber);
        String targetTopic = (overrideTopic != null && !overrideTopic.isBlank())
                ? overrideTopic.trim()
                : rec.getOriginalTopic();

        String payloadToSend = (patchedPayloadJson != null && !patchedPayloadJson.isBlank())
                ? patchedPayloadJson.trim()
                : rec.getRawPayload();

        // Validate JSON syntax before replaying onto Kafka
        try {
            objectMapper.readTree(payloadToSend);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid JSON payload supplied for DLQ replay: " + ex.getMessage());
        }

        int nextAttempt = (rec.getReplayCount() != null ? rec.getReplayCount() : 0) + 1;
        String replayEventId = (rec.getOriginalEventId() != null && !rec.getOriginalEventId().isBlank())
                ? rec.getOriginalEventId() + ":replay-" + nextAttempt
                : "replay-" + rec.getDlqRecordNumber() + "-" + nextAttempt;

        ProducerRecord<String, String> producerRecord = new ProducerRecord<>(
                targetTopic,
                rec.getMessageKey(),
                payloadToSend
        );
        producerRecord.headers().add("eventId", replayEventId.getBytes(StandardCharsets.UTF_8));
        producerRecord.headers().add("tenantId", rec.getTenantId().getBytes(StandardCharsets.UTF_8));
        if (rec.getEventType() != null && !rec.getEventType().isBlank()) {
            producerRecord.headers().add("eventType", rec.getEventType().getBytes(StandardCharsets.UTF_8));
        }

        kafkaTemplate.send(producerRecord);

        rec.setRawPayload(payloadToSend);
        rec.setReplayCount(nextAttempt);
        rec.setLastReplayedAt(Instant.now());
        rec.setReplayedByOperatorId(operatorId != null && !operatorId.isBlank() ? operatorId : "PLATFORM_OPS");
        rec.setStatus("REPLAYED");

        log.info("Replayed DLQ record {} to topic={} with replayEventId={}",
                rec.getDlqRecordNumber(), targetTopic, replayEventId);
        return dlqRepository.save(rec);
    }

    @Transactional
    public DeadLetterQueueRecord discardDlqMessage(String dlqRecordNumber, String reason, String operatorId) {
        DeadLetterQueueRecord rec = getByDlqNumber(dlqRecordNumber);
        rec.setStatus("DISCARDED");
        rec.setReplayedByOperatorId(operatorId != null && !operatorId.isBlank() ? operatorId : "PLATFORM_OPS");
        if (reason != null && !reason.isBlank()) {
            rec.setFailureReason(rec.getFailureReason() + " | Discarded: " + reason);
        }
        return dlqRepository.save(rec);
    }

    public DeadLetterQueueRecord getByDlqNumber(String dlqRecordNumber) {
        return dlqRepository.findByDlqRecordNumber(dlqRecordNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("DLQ record not found: " + dlqRecordNumber));
    }

    public List<DeadLetterQueueRecord> listDlqRecords(String status) {
        if (status != null && !status.isBlank()) {
            return dlqRepository.findByStatusOrderByFailedAtDesc(status.trim().toUpperCase());
        }
        return dlqRepository.findAllByOrderByFailedAtDesc();
    }

    // --- Health Probe Helper ---

    private ServiceNodeHealth probeService(String serviceName, int port, String baseUrl) {
        long start = System.currentTimeMillis();
        try {
            RestClient client = RestClient.builder().baseUrl(baseUrl).build();
            String body = client.get()
                    .uri("/actuator/health")
                    .retrieve()
                    .body(String.class);
            long elapsed = Math.max(1L, System.currentTimeMillis() - start);

            boolean isUp = body != null && body.toUpperCase().contains("UP");
            return ServiceNodeHealth.builder()
                    .serviceName(serviceName)
                    .port(port)
                    .baseUrl(baseUrl)
                    .status(isUp ? "UP" : "DOWN")
                    .responseTimeMs(elapsed)
                    .detail(isUp ? "Actuator UP" : "Unexpected health response")
                    .build();
        } catch (Exception ex) {
            long elapsed = Math.max(1L, System.currentTimeMillis() - start);
            return ServiceNodeHealth.builder()
                    .serviceName(serviceName)
                    .port(port)
                    .baseUrl(baseUrl)
                    .status("DOWN")
                    .responseTimeMs(elapsed)
                    .detail(ex.getMessage())
                    .build();
        }
    }

    private record ServiceEndpoint(int port, String baseUrl) {}
}
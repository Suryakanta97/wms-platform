package com.wms.tenant.webhook.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.tenant.webhook.dto.CreateWebhookSubscriptionRequest;
import com.wms.tenant.webhook.model.TenantWebhookSubscription;
import com.wms.tenant.webhook.model.WebhookDeliveryLog;
import com.wms.tenant.webhook.repository.TenantWebhookSubscriptionRepository;
import com.wms.tenant.webhook.repository.WebhookDeliveryLogRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class TenantWebhookService {

    private static final String TENANT_EVENTS_TOPIC = "wms.tenant.events";
    private static final int CIRCUIT_BREAKER_THRESHOLD = 10;

    private final TenantWebhookSubscriptionRepository subscriptionRepository;
    private final WebhookDeliveryLogRepository deliveryLogRepository;
    private final RestClient webhookRestClient;
    private final OutboxPublisher outboxPublisher;
    private final ObjectMapper objectMapper;

    public TenantWebhookService(
            TenantWebhookSubscriptionRepository subscriptionRepository,
            WebhookDeliveryLogRepository deliveryLogRepository,
            @Qualifier("webhookOutboundRestClient") RestClient webhookRestClient,
            OutboxPublisher outboxPublisher,
            ObjectMapper objectMapper) {
        this.subscriptionRepository = subscriptionRepository;
        this.deliveryLogRepository = deliveryLogRepository;
        this.webhookRestClient = webhookRestClient;
        this.outboxPublisher = outboxPublisher;
        this.objectMapper = objectMapper;
    }

    // --- Subscription Management ---

    @Transactional
    public Map<String, Object> createSubscription(CreateWebhookSubscriptionRequest req) {
        String tenantId = requireTenantId();

        String code = (req.getSubscriptionCode() != null && !req.getSubscriptionCode().isBlank())
                ? req.getSubscriptionCode().trim().toUpperCase()
                : "WHK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        subscriptionRepository.findByTenantIdAndSubscriptionCode(tenantId, code)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Webhook subscription already exists: " + code);
                });

        String rawSecret = (req.getSigningSecret() != null && !req.getSigningSecret().isBlank())
                ? req.getSigningSecret().trim()
                : generateHexSecret();

        TenantWebhookSubscription sub = new TenantWebhookSubscription();
        sub.setTenantId(tenantId);
        sub.setWarehouseId(req.getFilterWarehouseId() != null && !req.getFilterWarehouseId().isBlank()
                ? req.getFilterWarehouseId().trim()
                : "ALL");
        sub.setSubscriptionCode(code);
        sub.setSubscriptionName(req.getSubscriptionName().trim());
        sub.setFilterWarehouseId(req.getFilterWarehouseId());
        sub.setOwnerCustomerCode(req.getOwnerCustomerCode());
        sub.setTargetUrl(req.getTargetUrl().trim());
        sub.setDeliveryMode(req.getDeliveryMode() != null
                ? req.getDeliveryMode().trim().toUpperCase()
                : "SIMULATED_DELIVERY");
        sub.setSubscribedEventTypes(req.getSubscribedEventTypes().stream()
                .map(e -> e.trim().toUpperCase())
                .toList());
        sub.setSigningSecret(rawSecret);
        sub.setSecretKeyHint("****" + rawSecret.substring(Math.max(0, rawSecret.length() - 4)));
        sub.setCustomHeaders(req.getCustomHeaders());
        sub.setTimeoutMs(req.getTimeoutMs() != null ? req.getTimeoutMs() : 5000);
        sub.setMaxRetryAttempts(req.getMaxRetryAttempts() != null ? req.getMaxRetryAttempts() : 3);
        sub.setStatus("ACTIVE");
        sub.setActive(true);

        TenantWebhookSubscription saved = subscriptionRepository.save(sub);

        outboxPublisher.recordEvent(
                tenantId,
                "TenantWebhookSubscription",
                saved.getId(),
                "TENANT_WEBHOOK_SUBSCRIBED",
                TENANT_EVENTS_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("subscriptionCode", saved.getSubscriptionCode()),
                        Map.entry("targetUrl", saved.getTargetUrl()),
                        Map.entry("subscribedEventTypes", saved.getSubscribedEventTypes())
                )
        );

        // Return the signingSecret once upon creation so the client can store it securely
        return Map.ofEntries(
                Map.entry("subscription", saved),
                Map.entry("signingSecretOnce", rawSecret)
        );
    }

    @Transactional
    public Map<String, Object> rotateSigningSecret(String subscriptionCode) {
        TenantWebhookSubscription sub = getSubscriptionByCode(subscriptionCode);
        String newSecret = generateHexSecret();
        sub.setSigningSecret(newSecret);
        sub.setSecretKeyHint("****" + newSecret.substring(newSecret.length() - 4));
        TenantWebhookSubscription saved = subscriptionRepository.save(sub);

        return Map.ofEntries(
                Map.entry("subscriptionCode", saved.getSubscriptionCode()),
                Map.entry("secretKeyHint", saved.getSecretKeyHint()),
                Map.entry("signingSecretOnce", newSecret)
        );
    }

    @Transactional
    public TenantWebhookSubscription setSubscriptionActive(String subscriptionCode, boolean active) {
        TenantWebhookSubscription sub = getSubscriptionByCode(subscriptionCode);
        sub.setActive(active);
        sub.setStatus(active ? "ACTIVE" : "PAUSED");
        if (active) {
            sub.setConsecutiveFailures(0);
        }
        return subscriptionRepository.save(sub);
    }

    // --- Event Fan-Out & Signed Delivery Execution ---

    @Transactional
    public List<WebhookDeliveryLog> dispatchEventToSubscribers(
            String tenantId,
            String warehouseId,
            String sourceEventId,
            String eventType,
            Map<String, Object> eventPayload) {

        String normalizedEvent = eventType.trim().toUpperCase();
        String eventOwner = eventPayload.get("ownerCustomerCode") != null
                ? String.valueOf(eventPayload.get("ownerCustomerCode"))
                : "";

        List<TenantWebhookSubscription> activeSubs = subscriptionRepository.findByTenantIdAndActiveTrue(tenantId);
        List<WebhookDeliveryLog> deliveries = new ArrayList<>();

        for (TenantWebhookSubscription sub : activeSubs) {
            if (!matchesSubscription(sub, warehouseId, eventOwner, normalizedEvent)) {
                continue;
            }
            deliveries.add(executeSingleDelivery(tenantId, warehouseId, sub, sourceEventId, normalizedEvent, eventPayload, 1));
        }
        return deliveries;
    }

    @Transactional
    public WebhookDeliveryLog sendTestPing(String subscriptionCode) {
        String tenantId = requireTenantId();
        TenantWebhookSubscription sub = getSubscriptionByCode(subscriptionCode);
        String warehouseId = sub.getFilterWarehouseId() != null && !sub.getFilterWarehouseId().isBlank()
                ? sub.getFilterWarehouseId()
                : "WH_BLR_01";

        Map<String, Object> pingPayload = Map.ofEntries(
                Map.entry("eventType", "WEBHOOK_TEST_PING"),
                Map.entry("tenantId", tenantId),
                Map.entry("warehouseId", warehouseId),
                Map.entry("subscriptionCode", sub.getSubscriptionCode()),
                Map.entry("timestamp", Instant.now().toString()),
                Map.entry("message", "WMS Platform webhook connectivity & HMAC-SHA256 verification ping")
        );

        return executeSingleDelivery(
                tenantId,
                warehouseId,
                sub,
                "PING-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                "WEBHOOK_TEST_PING",
                pingPayload,
                1
        );
    }

    @Transactional
    public WebhookDeliveryLog retryDelivery(String deliveryNumber) {
        String tenantId = requireTenantId();
        WebhookDeliveryLog prev = deliveryLogRepository.findByTenantIdAndDeliveryNumber(
                        tenantId, deliveryNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Webhook delivery log not found: " + deliveryNumber));

        if ("DELIVERED".equals(prev.getDeliveryStatus())) {
            throw new IllegalStateException("Webhook delivery is already DELIVERED: " + deliveryNumber);
        }

        TenantWebhookSubscription sub = getSubscriptionByCode(prev.getSubscriptionCode());
        Map<String, Object> parsedPayload = parseJsonSafe(prev.getRequestPayloadJson());

        return executeSingleDelivery(
                tenantId,
                prev.getWarehouseId(),
                sub,
                prev.getSourceEventId(),
                prev.getEventType(),
                parsedPayload,
                prev.getAttemptCount() + 1
        );
    }

    public TenantWebhookSubscription getSubscriptionByCode(String subscriptionCode) {
        String tenantId = requireTenantId();
        return subscriptionRepository.findByTenantIdAndSubscriptionCode(
                        tenantId, subscriptionCode.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Webhook subscription not found: " + subscriptionCode));
    }

    public List<TenantWebhookSubscription> listSubscriptions() {
        return subscriptionRepository.findByTenantId(requireTenantId());
    }

    public List<WebhookDeliveryLog> listDeliveries(String subscriptionCode, String status) {
        String tenantId = requireTenantId();
        if (subscriptionCode != null && !subscriptionCode.isBlank()) {
            return deliveryLogRepository.findByTenantIdAndSubscriptionCodeOrderByAttemptedAtDesc(
                    tenantId, subscriptionCode.trim().toUpperCase());
        }
        if (status != null && !status.isBlank()) {
            return deliveryLogRepository.findByTenantIdAndDeliveryStatusOrderByAttemptedAtDesc(
                    tenantId, status.trim().toUpperCase());
        }
        return deliveryLogRepository.findByTenantIdOrderByAttemptedAtDesc(tenantId);
    }

    // --- Internal Delivery & HMAC Signing Helpers ---

    private WebhookDeliveryLog executeSingleDelivery(
            String tenantId,
            String warehouseId,
            TenantWebhookSubscription sub,
            String sourceEventId,
            String eventType,
            Map<String, Object> payload,
            int attemptNumber) {

        Instant start = Instant.now();
        String deliveryNo = "DLV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("deliveryId", deliveryNo);
        envelope.put("eventId", sourceEventId);
        envelope.put("eventType", eventType);
        envelope.put("tenantId", tenantId);
        envelope.put("warehouseId", warehouseId);
        envelope.put("occurredAt", start.toString());
        envelope.put("data", payload);

        String jsonBody = serializeJson(envelope);
        String signature = "sha256=" + computeHmacSha256Hex(sub.getSigningSecret(), jsonBody);

        WebhookDeliveryLog logRec = new WebhookDeliveryLog();
        logRec.setTenantId(tenantId);
        logRec.setWarehouseId(warehouseId != null && !warehouseId.isBlank() ? warehouseId : "ALL");
        logRec.setDeliveryNumber(deliveryNo);
        logRec.setSubscriptionCode(sub.getSubscriptionCode());
        logRec.setOwnerCustomerCode(sub.getOwnerCustomerCode());
        logRec.setTargetUrl(sub.getTargetUrl());
        logRec.setDeliveryMode(sub.getDeliveryMode());
        logRec.setSourceEventId(sourceEventId);
        logRec.setEventType(eventType);
        logRec.setSignatureHeader(signature);
        logRec.setRequestPayloadJson(jsonBody);
        logRec.setAttemptCount(attemptNumber);
        logRec.setMaxAttempts(sub.getMaxRetryAttempts() != null ? sub.getMaxRetryAttempts() : 3);
        logRec.setAttemptedAt(start);

        if ("SIMULATED_DELIVERY".equalsIgnoreCase(sub.getDeliveryMode())) {
            logRec.setHttpStatusCode(200);
            logRec.setResponseSnippet("{\"acknowledged\":true,\"mode\":\"SIMULATED_DELIVERY\"}");
            logRec.setDurationMs(4L);
            logRec.setDeliveryStatus("DELIVERED");

            sub.setTotalDeliveredCount((sub.getTotalDeliveredCount() != null ? sub.getTotalDeliveredCount() : 0L) + 1L);
            sub.setConsecutiveFailures(0);
            sub.setLastDeliveredAt(start);
            subscriptionRepository.save(sub);

            return deliveryLogRepository.save(logRec);
        }

        // LIVE_HTTP_POST dispatch
        try {
            RestClient.RequestBodySpec reqSpec = webhookRestClient.post()
                    .uri(sub.getTargetUrl())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Wms-Delivery-Id", deliveryNo)
                    .header("X-Wms-Event-Id", sourceEventId)
                    .header("X-Wms-Event-Type", eventType)
                    .header("X-Wms-Signature-256", signature);

            if (sub.getCustomHeaders() != null) {
                for (Map.Entry<String, String> h : sub.getCustomHeaders().entrySet()) {
                    reqSpec = reqSpec.header(h.getKey(), h.getValue());
                }
            }

            ResponseEntity<String> resp = reqSpec.body(jsonBody).retrieve().toEntity(String.class);
            long elapsed = Math.max(1L, Instant.now().toEpochMilli() - start.toEpochMilli());
            int statusCode = resp.getStatusCode().value();

            logRec.setHttpStatusCode(statusCode);
            logRec.setDurationMs(elapsed);
            String bodySnippet = resp.getBody() != null
                    ? resp.getBody().substring(0, Math.min(300, resp.getBody().length()))
                    : "";
            logRec.setResponseSnippet(bodySnippet);

            if (statusCode >= 200 && statusCode < 300) {
                logRec.setDeliveryStatus("DELIVERED");
                sub.setTotalDeliveredCount((sub.getTotalDeliveredCount() != null ? sub.getTotalDeliveredCount() : 0L) + 1L);
                sub.setConsecutiveFailures(0);
                sub.setLastDeliveredAt(Instant.now());
            } else {
                handleDeliveryFailure(sub, logRec, "Non-2xx HTTP status: " + statusCode);
            }
        } catch (Exception ex) {
            long elapsed = Math.max(1L, Instant.now().toEpochMilli() - start.toEpochMilli());
            logRec.setHttpStatusCode(502);
            logRec.setDurationMs(elapsed);
            handleDeliveryFailure(sub, logRec, ex.getMessage());
        }

        subscriptionRepository.save(sub);
        return deliveryLogRepository.save(logRec);
    }

    private void handleDeliveryFailure(TenantWebhookSubscription sub, WebhookDeliveryLog logRec, String reason) {
        logRec.setErrorMessage(reason);
        int maxRetries = logRec.getMaxAttempts() != null ? logRec.getMaxAttempts() : 3;
        if (logRec.getAttemptCount() < maxRetries) {
            logRec.setDeliveryStatus("RETRY_SCHEDULED");
            logRec.setNextRetryAt(Instant.now().plus(logRec.getAttemptCount() * 60L, ChronoUnit.SECONDS));
        } else {
            logRec.setDeliveryStatus("FAILED_EXHAUSTED");
        }

        int failures = (sub.getConsecutiveFailures() != null ? sub.getConsecutiveFailures() : 0) + 1;
        sub.setTotalFailedCount((sub.getTotalFailedCount() != null ? sub.getTotalFailedCount() : 0L) + 1L);
        sub.setConsecutiveFailures(failures);
        sub.setLastFailureReason(reason);
        if (failures >= CIRCUIT_BREAKER_THRESHOLD) {
            sub.setActive(false);
            sub.setStatus("SUSPENDED_CIRCUIT_OPEN");
        }
    }

    private boolean matchesSubscription(
            TenantWebhookSubscription sub, String warehouseId, String eventOwner, String eventType) {

        if (sub.getFilterWarehouseId() != null && !sub.getFilterWarehouseId().isBlank()
                && !"ALL".equalsIgnoreCase(sub.getFilterWarehouseId())
                && warehouseId != null && !warehouseId.isBlank()
                && !sub.getFilterWarehouseId().equalsIgnoreCase(warehouseId)) {
            return false;
        }

        if (sub.getOwnerCustomerCode() != null && !sub.getOwnerCustomerCode().isBlank()
                && !"*".equals(sub.getOwnerCustomerCode())
                && !eventOwner.isBlank()
                && !sub.getOwnerCustomerCode().equalsIgnoreCase(eventOwner)) {
            return false;
        }

        List<String> subscribed = sub.getSubscribedEventTypes();
        return subscribed != null && (subscribed.contains("*") || subscribed.contains(eventType));
    }

    private String computeHmacSha256Hex(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC-SHA256 signing error", ex);
        }
    }

    private String generateHexSecret() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private String serializeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonSafe(String json) {
        try {
            Map<String, Object> root = objectMapper.readValue(json, Map.class);
            if (root.get("data") instanceof Map<?, ?> dataMap) {
                Map<String, Object> clean = new LinkedHashMap<>();
                dataMap.forEach((k, v) -> clean.put(String.valueOf(k), v));
                return clean;
            }
            return root;
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private String requireTenantId() {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("X-Tenant-Id header is required");
        }
        return tenantId;
    }
}
package com.wms.tenant.webhook.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "tenant_webhook_delivery_logs")
@CompoundIndex(name = "idx_tenant_whk_deliv_id", def = "{'tenantId': 1, 'deliveryNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_whk_deliv_sub", def = "{'tenantId': 1, 'subscriptionCode': 1, 'createdAt': -1}")
@CompoundIndex(name = "idx_tenant_whk_deliv_status", def = "{'tenantId': 1, 'deliveryStatus': 1}")
public class WebhookDeliveryLog extends TenantAwareDocument {

    private String deliveryNumber;             // e.g., DLV-2026-8F12A09B
    private String subscriptionCode;
    private String ownerCustomerCode;
    private String targetUrl;
    private String deliveryMode;

    private String sourceEventId;
    private String eventType;
    private String signatureHeader;            // sha256=<hmac_hex>

    private String requestPayloadJson;
    private Integer httpStatusCode;
    private String responseSnippet;
    private Long durationMs;

    private Integer attemptCount = 1;
    private Integer maxAttempts = 3;
    private String errorMessage;

    private Instant attemptedAt;
    private Instant nextRetryAt;

    // DELIVERED | RETRY_SCHEDULED | FAILED_EXHAUSTED
    private String deliveryStatus;

    private Map<String, Object> metadata;
}
package com.wms.tenant.webhook.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "tenant_webhook_subscriptions")
@CompoundIndex(name = "idx_tenant_whk_code", def = "{'tenantId': 1, 'subscriptionCode': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_whk_active", def = "{'tenantId': 1, 'active': 1}")
public class TenantWebhookSubscription extends TenantAwareDocument {

    @NotBlank
    private String subscriptionCode;           // e.g., WHK-ERP-SYNC-01

    @NotBlank
    private String subscriptionName;

    // Optional warehouse or 3PL brand-owner filters (null/blank = all warehouses / all owners in tenant)
    private String filterWarehouseId;
    private String ownerCustomerCode;

    @NotBlank
    private String targetUrl;                  // e.g., https://erp.client.example.com/webhooks/wms

    // LIVE_HTTP_POST | SIMULATED_DELIVERY
    private String deliveryMode = "SIMULATED_DELIVERY";

    // Event types to subscribe (e.g., ["GRN_COMPLETED", "SHIPMENT_DISPATCHED", "SHIPMENT_DELIVERED"] or ["*"])
    @NotEmpty
    private List<String> subscribedEventTypes = new ArrayList<>();

    // HMAC-SHA256 secret used to compute X-Wms-Signature-256 header
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String signingSecret;

    private String secretKeyHint;              // Last 4 chars of signingSecret for UI display
    private Map<String, String> customHeaders;

    private Integer timeoutMs = 5000;
    private Integer maxRetryAttempts = 3;

    // Telemetry & Circuit Health
    private Long totalDeliveredCount = 0L;
    private Long totalFailedCount = 0L;
    private Integer consecutiveFailures = 0;
    private Instant lastDeliveredAt;
    private String lastFailureReason;

    // ACTIVE | PAUSED | SUSPENDED_CIRCUIT_OPEN
    private String status = "ACTIVE";
    private boolean active = true;
}
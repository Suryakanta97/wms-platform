package com.wms.tenant.webhook.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class CreateWebhookSubscriptionRequest {

    private String subscriptionCode;           // Auto-generated as WHK-<UUID> if omitted

    @NotBlank
    private String subscriptionName;

    private String filterWarehouseId;
    private String ownerCustomerCode;

    @NotBlank
    private String targetUrl;

    // SIMULATED_DELIVERY (default for safe local testing) | LIVE_HTTP_POST
    private String deliveryMode = "SIMULATED_DELIVERY";

    @NotEmpty
    private List<String> subscribedEventTypes;

    // Optional explicit HMAC secret; auto-generated 32-char hex secret if omitted
    private String signingSecret;
    private Map<String, String> customHeaders;
    private Integer timeoutMs = 5000;
    private Integer maxRetryAttempts = 3;
}
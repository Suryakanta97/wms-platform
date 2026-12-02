package com.wms.tenant.webhook.controller;

import com.wms.common.api.ApiResponse;
import com.wms.tenant.webhook.dto.CreateWebhookSubscriptionRequest;
import com.wms.tenant.webhook.model.TenantWebhookSubscription;
import com.wms.tenant.webhook.model.WebhookDeliveryLog;
import com.wms.tenant.webhook.service.TenantWebhookService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/tenants/webhooks")
@RequiredArgsConstructor
public class TenantWebhookController {

    private final TenantWebhookService webhookService;

    @PostMapping("/subscriptions")
    public ResponseEntity<ApiResponse<Object>> createSubscription(
            @Valid @RequestBody CreateWebhookSubscriptionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) webhookService.createSubscription(request),
                "Outbound tenant webhook subscription created (store signingSecretOnce securely)"));
    }

    @GetMapping("/subscriptions")
    public ResponseEntity<ApiResponse<List<TenantWebhookSubscription>>> listSubscriptions() {
        return ResponseEntity.ok(ApiResponse.ok(
                webhookService.listSubscriptions(), "Webhook subscriptions retrieved"));
    }

    @GetMapping("/subscriptions/{subscriptionCode}")
    public ResponseEntity<ApiResponse<TenantWebhookSubscription>> getSubscription(
            @PathVariable String subscriptionCode) {
        return ResponseEntity.ok(ApiResponse.ok(
                webhookService.getSubscriptionByCode(subscriptionCode), "Webhook subscription retrieved"));
    }

    @PostMapping("/subscriptions/{subscriptionCode}/rotate-secret")
    public ResponseEntity<ApiResponse<Object>> rotateSecret(
            @PathVariable String subscriptionCode) {
        return ResponseEntity.ok(ApiResponse.ok(
                (Object) webhookService.rotateSigningSecret(subscriptionCode),
                "Webhook HMAC-SHA256 signing secret rotated"));
    }

    @PostMapping("/subscriptions/{subscriptionCode}/status")
    public ResponseEntity<ApiResponse<TenantWebhookSubscription>> toggleStatus(
            @PathVariable String subscriptionCode,
            @RequestBody Map<String, Object> body) {
        boolean active = body.get("active") == null || Boolean.parseBoolean(String.valueOf(body.get("active")));
        return ResponseEntity.ok(ApiResponse.ok(
                webhookService.setSubscriptionActive(subscriptionCode, active),
                active ? "Webhook subscription activated" : "Webhook subscription paused"));
    }

    @PostMapping("/subscriptions/{subscriptionCode}/test")
    public ResponseEntity<ApiResponse<WebhookDeliveryLog>> testPing(@PathVariable String subscriptionCode) {
        return ResponseEntity.ok(ApiResponse.ok(
                webhookService.sendTestPing(subscriptionCode),
                "Signed test webhook ping dispatched"));
    }

    @GetMapping("/deliveries")
    public ResponseEntity<ApiResponse<List<WebhookDeliveryLog>>> listDeliveries(
            @RequestParam(required = false) String subscriptionCode,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                webhookService.listDeliveries(subscriptionCode, status),
                "Webhook delivery audit logs retrieved"));
    }

    @PostMapping("/deliveries/{deliveryNumber}/retry")
    public ResponseEntity<ApiResponse<WebhookDeliveryLog>> retryDelivery(@PathVariable String deliveryNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                webhookService.retryDelivery(deliveryNumber),
                "Webhook delivery retried"));
    }
}
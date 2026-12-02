package com.wms.tenant.webhook.repository;

import com.wms.tenant.webhook.model.WebhookDeliveryLog;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface WebhookDeliveryLogRepository extends MongoRepository<WebhookDeliveryLog, String> {

    List<WebhookDeliveryLog> findByTenantIdOrderByAttemptedAtDesc(String tenantId);

    List<WebhookDeliveryLog> findByTenantIdAndSubscriptionCodeOrderByAttemptedAtDesc(
            String tenantId, String subscriptionCode);

    List<WebhookDeliveryLog> findByTenantIdAndDeliveryStatusOrderByAttemptedAtDesc(
            String tenantId, String deliveryStatus);

    Optional<WebhookDeliveryLog> findByTenantIdAndDeliveryNumber(
            String tenantId, String deliveryNumber);
}
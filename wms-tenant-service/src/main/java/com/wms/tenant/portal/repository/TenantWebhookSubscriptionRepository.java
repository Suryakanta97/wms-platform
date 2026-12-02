package com.wms.tenant.webhook.repository;

import com.wms.tenant.webhook.model.TenantWebhookSubscription;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface TenantWebhookSubscriptionRepository extends MongoRepository<TenantWebhookSubscription, String> {

    List<TenantWebhookSubscription> findByTenantId(String tenantId);

    List<TenantWebhookSubscription> findByTenantIdAndActiveTrue(String tenantId);

    Optional<TenantWebhookSubscription> findByTenantIdAndSubscriptionCode(
            String tenantId, String subscriptionCode);
}
package com.wms.analytics.repository;

import com.wms.analytics.model.BillingActivity;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface BillingActivityRepository extends MongoRepository<BillingActivity, String> {
    List<BillingActivity> findByTenantId(String tenantId);
    Optional<BillingActivity> findByIdAndTenantId(String id, String tenantId);
}

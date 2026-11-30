package com.wms.rules.repository;

import com.wms.rules.model.TenantRule;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface TenantRuleRepository extends MongoRepository<TenantRule, String> {
    List<TenantRule> findByTenantId(String tenantId);
    Optional<TenantRule> findByIdAndTenantId(String id, String tenantId);
}

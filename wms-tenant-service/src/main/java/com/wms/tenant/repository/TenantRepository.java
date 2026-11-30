package com.wms.tenant.repository;

import com.wms.tenant.model.Tenant;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;
import java.util.Optional;

public interface TenantRepository extends MongoRepository<Tenant, String> {
    List<Tenant> findByTenantId(String tenantId);
    Optional<Tenant> findByIdAndTenantId(String id, String tenantId);
}

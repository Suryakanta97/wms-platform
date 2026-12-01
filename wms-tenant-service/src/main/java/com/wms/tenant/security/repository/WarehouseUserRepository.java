package com.wms.tenant.security.repository;

import com.wms.tenant.security.model.WarehouseUser;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface WarehouseUserRepository extends MongoRepository<WarehouseUser, String> {

    List<WarehouseUser> findByTenantId(String tenantId);

    Optional<WarehouseUser> findByTenantIdAndUsername(String tenantId, String username);

    Optional<WarehouseUser> findByTenantIdAndOperatorBadgeCode(String tenantId, String operatorBadgeCode);
}
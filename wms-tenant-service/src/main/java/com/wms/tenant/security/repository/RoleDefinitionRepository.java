package com.wms.tenant.security.repository;

import com.wms.tenant.security.model.RoleDefinition;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface RoleDefinitionRepository extends MongoRepository<RoleDefinition, String> {

    List<RoleDefinition> findByTenantId(String tenantId);

    List<RoleDefinition> findByTenantIdAndRoleCodeInAndActiveTrue(String tenantId, List<String> roleCodes);

    Optional<RoleDefinition> findByTenantIdAndRoleCode(String tenantId, String roleCode);
}
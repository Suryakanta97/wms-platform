package com.wms.tenant.security.repository;

import com.wms.tenant.security.model.SecurityAuditLog;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface SecurityAuditLogRepository extends MongoRepository<SecurityAuditLog, String> {

    List<SecurityAuditLog> findByTenantIdOrderByOccurredAtDesc(String tenantId);

    List<SecurityAuditLog> findByTenantIdAndOutcomeOrderByOccurredAtDesc(String tenantId, String outcome);

    List<SecurityAuditLog> findByTenantIdAndActorUsernameOrderByOccurredAtDesc(String tenantId, String actorUsername);
}
package com.wms.tenant.security.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "security_audit_logs")
@CompoundIndex(name = "idx_tenant_audit_no", def = "{'tenantId': 1, 'auditNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_audit_time", def = "{'tenantId': 1, 'warehouseId': 1, 'occurredAt': -1}")
@CompoundIndex(name = "idx_tenant_audit_actor", def = "{'tenantId': 1, 'actorUsername': 1, 'occurredAt': -1}")
public class SecurityAuditLog extends TenantAwareDocument {

    private String auditNumber;                // e.g., AUD-2026-8F12A09B
    private Instant occurredAt;

    // AUTH_LOGIN_SUCCESS | AUTH_LOGIN_FAILED | ACCOUNT_LOCKED | ACCESS_GRANTED | ACCESS_DENIED |
    // ROLE_UPDATED | USER_PROVISIONED | SUPERVISOR_OVERRIDE
    private String eventCategory;

    private String actorUsername;
    private String actorOperatorBadge;
    private String targetResourceType;         // e.g., SHIPMENT_DISPATCH, CYCLE_COUNT, BILLING_INVOICE, USER_ACCOUNT
    private String targetResourceId;
    private String requiredPermission;

    // ALLOWED | DENIED
    private String outcome;
    private String denialReason;

    private String sourceIpAddress;
    private String deviceOrStationId;

    private Map<String, Object> details;
}
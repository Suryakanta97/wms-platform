package com.wms.tenant.security.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "security_warehouse_users")
@CompoundIndex(name = "idx_tenant_username", def = "{'tenantId': 1, 'username': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_operator_badge", def = "{'tenantId': 1, 'operatorBadgeCode': 1}")
public class WarehouseUser extends TenantAwareDocument {

    @NotBlank
    private String username;                   // e.g., suresh.supervisor or op_pick_01

    @NotBlank
    private String fullName;

    private String email;
    private String phoneNumber;
    private String operatorBadgeCode;          // RF handheld barcode badge ID (e.g., OP_PICK_01)

    @JsonIgnore
    private String passwordHash;

    @JsonIgnore
    private String passwordSalt;

    // Assigned RBAC Roles
    private List<String> roleCodes = new ArrayList<>();

    // Direct user-specific permission grants/overrides on top of role permissions
    private List<String> extraPermissions = new ArrayList<>();

    // Multi-Warehouse & 3PL Sub-Customer Data Isolation Scopes
    // ["*"] allows all warehouses in the tenant; otherwise explicit IDs like ["WH_BLR_01"]
    private List<String> allowedWarehouseIds = new ArrayList<>();

    // Empty or ["*"] allows all 3PL brand owners; otherwise restricts user to specific ownerCustomerCodes
    private List<String> allowedOwnerCustomerCodes = new ArrayList<>();

    // Shift-Based Access Governance
    // FLEX_24X7 | MORNING_SHIFT (06:00-14:30) | AFTERNOON_SHIFT (14:00-22:30) | NIGHT_SHIFT (22:00-06:30)
    private String shiftPolicyCode = "FLEX_24X7";
    private String shiftTimeZone = "Asia/Kolkata";
    private boolean enforceShiftWindow = false;

    // Security Telemetry & Lockout State
    // ACTIVE | LOCKED | SUSPENDED
    private String accountStatus = "ACTIVE";
    private Integer failedLoginAttempts = 0;
    private Instant lockedUntil;
    private Instant lastLoginAt;
    private String lastLoginIpOrDevice;

    private Map<String, Object> customAttributes;
}
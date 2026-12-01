package com.wms.tenant.security.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.tenant.security.dto.AuthTokenResponse;
import com.wms.tenant.security.dto.AuthenticateUserRequest;
import com.wms.tenant.security.dto.AuthorizeActionRequest;
import com.wms.tenant.security.dto.AuthorizeActionResponse;
import com.wms.tenant.security.dto.CreateRoleRequest;
import com.wms.tenant.security.dto.CreateWarehouseUserRequest;
import com.wms.tenant.security.model.RoleDefinition;
import com.wms.tenant.security.model.SecurityAuditLog;
import com.wms.tenant.security.model.WarehouseUser;
import com.wms.tenant.security.repository.RoleDefinitionRepository;
import com.wms.tenant.security.repository.SecurityAuditLogRepository;
import com.wms.tenant.security.repository.WarehouseUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SecurityRbacService {

    private static final String TENANT_EVENTS_TOPIC = "wms.tenant.events";
    private static final int MAX_FAILED_ATTEMPTS = 5;

    private final RoleDefinitionRepository roleRepository;
    private final WarehouseUserRepository userRepository;
    private final SecurityAuditLogRepository auditRepository;
    private final OutboxPublisher outboxPublisher;
    private final ObjectMapper objectMapper;

    @Value("${wms.security.jwt.secret:wms-platform-enterprise-hmac-sha256-secret-key-2026}")
    private String jwtSecret;

    @Value("${wms.security.jwt.ttl-hours:12}")
    private long jwtTtlHours;

    // --- Role Management ---

    @Transactional
    public List<RoleDefinition> bootstrapStandardRoles() {
        String tenantId = requireTenantId();
        List<RoleDefinition> seeded = new ArrayList<>();

        seeded.add(upsertBuiltInRole(tenantId, "TENANT_SUPER_ADMIN", "Tenant Super Administrator",
                "Full unrestricted access across all warehouses, operations, billing, and security",
                List.of("*"), 10_000_000.0, 10_000_000.0, true));

        seeded.add(upsertBuiltInRole(tenantId, "WAREHOUSE_MANAGER", "Warehouse Operations Manager",
                "Full operational, inventory adjustment, dispatch release, and override authority",
                List.of("INBOUND_RECEIVE", "QC_APPROVE", "PUTAWAY_EXECUTE", "INVENTORY_ADJUST_APPROVE",
                        "CYCLE_COUNT_POST", "STOCK_TAKE_POST", "ORDER_RELEASE", "WAVE_RELEASE",
                        "PICK_EXECUTE", "PACK_SEAL", "SHIPMENT_DISPATCH", "RMA_DISPOSITION",
                        "PRINTER_ADMIN", "EDI_ADMIN", "ANALYTICS_VIEW"),
                500_000.0, 250_000.0, true));

        seeded.add(upsertBuiltInRole(tenantId, "INVENTORY_CONTROLLER", "Inventory & Audit Controller",
                "Manages cycle counts, wall-to-wall stock takes, transfers, and inventory adjustments",
                List.of("INVENTORY_VIEW", "INVENTORY_ADJUST_APPROVE", "CYCLE_COUNT_POST",
                        "STOCK_TAKE_POST", "STOCK_TRANSFER_EXECUTE", "QC_APPROVE", "ANALYTICS_VIEW"),
                250_000.0, 50_000.0, false));

        seeded.add(upsertBuiltInRole(tenantId, "DISPATCH_SUPERVISOR", "Outbound Staging & Dispatch Supervisor",
                "Controls waves, loading verification, trailer sealing, BOL/Gate-out release, and EDI",
                List.of("ORDER_RELEASE", "WAVE_RELEASE", "PACK_SEAL", "STAGING_EXECUTE",
                        "LOADING_VERIFY", "SHIPMENT_DISPATCH", "PRINTER_ADMIN", "EDI_ADMIN"),
                0.0, 0.0, true));

        seeded.add(upsertBuiltInRole(tenantId, "RF_FLOOR_OPERATOR", "RF Handheld Floor Operator",
                "Executes receiving, putaway, picking, packing, staging, loading, and blind cycle counts",
                List.of("INBOUND_RECEIVE", "PUTAWAY_EXECUTE", "PICK_EXECUTE", "SORT_EXECUTE",
                        "PACK_SEAL", "STAGING_EXECUTE", "LOADING_VERIFY", "CYCLE_COUNT_SUBMIT"),
                0.0, 0.0, false));

        seeded.add(upsertBuiltInRole(tenantId, "BILLING_FINANCE_MANAGER", "3PL Billing & Finance Manager",
                "Manages 3PL rate cards, VAS charges, credit memo approvals, and customer invoicing",
                List.of("BILLING_RATE_ADMIN", "BILLING_INVOICE_ISSUE", "RMA_CREDIT_APPROVE", "ANALYTICS_VIEW"),
                0.0, 1_000_000.0, false));

        return seeded;
    }

    @Transactional
    public RoleDefinition createRole(CreateRoleRequest req) {
        String tenantId = requireTenantId();
        String code = req.getRoleCode().trim().toUpperCase();

        roleRepository.findByTenantIdAndRoleCode(tenantId, code)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Role already exists: " + code);
                });

        RoleDefinition role = new RoleDefinition();
        role.setTenantId(tenantId);
        role.setWarehouseId("ALL");
        role.setRoleCode(code);
        role.setRoleName(req.getRoleName().trim());
        role.setDescription(req.getDescription());
        role.setPermissions(req.getPermissions().stream().map(p -> p.trim().toUpperCase()).toList());
        role.setMaxAdjustmentApprovalValue(req.getMaxAdjustmentApprovalValue() != null ? req.getMaxAdjustmentApprovalValue() : 0.0);
        role.setMaxCreditMemoApprovalAmount(req.getMaxCreditMemoApprovalAmount() != null ? req.getMaxCreditMemoApprovalAmount() : 0.0);
        role.setCanOverrideHoldOrValidation(req.isCanOverrideHoldOrValidation());
        role.setSystemBuiltIn(false);
        role.setActive(true);
        role.setCustomAttributes(req.getCustomAttributes());

        return roleRepository.save(role);
    }

    public List<RoleDefinition> listRoles() {
        return roleRepository.findByTenantId(requireTenantId());
    }

    // --- User Provisioning & Access Scope Updates ---

    @Transactional
    public WarehouseUser createUser(CreateWarehouseUserRequest req) {
        String tenantId = requireTenantId();
        String username = req.getUsername().trim().toLowerCase();

        userRepository.findByTenantIdAndUsername(tenantId, username)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Username already exists in tenant: " + username);
                });

        List<String> normalizedRoles = req.getRoleCodes().stream()
                .map(r -> r.trim().toUpperCase())
                .toList();

        // Validate that every referenced role exists in this tenant
        List<RoleDefinition> validRoles = roleRepository.findByTenantIdAndRoleCodeInAndActiveTrue(tenantId, normalizedRoles);
        if (validRoles.size() != normalizedRoles.size()) {
            throw new IllegalArgumentException("One or more roleCodes are invalid or inactive: " + normalizedRoles);
        }

        String salt = generateSalt();
        String hash = hashPassword(req.getPassword(), salt);

        WarehouseUser user = new WarehouseUser();
        user.setTenantId(tenantId);
        user.setWarehouseId(
                (req.getAllowedWarehouseIds() != null && !req.getAllowedWarehouseIds().isEmpty())
                        ? req.getAllowedWarehouseIds().getFirst()
                        : "ALL"
        );
        user.setUsername(username);
        user.setFullName(req.getFullName().trim());
        user.setEmail(req.getEmail());
        user.setPhoneNumber(req.getPhoneNumber());
        user.setOperatorBadgeCode(req.getOperatorBadgeCode() != null && !req.getOperatorBadgeCode().isBlank()
                ? req.getOperatorBadgeCode().trim().toUpperCase()
                : username.toUpperCase());
        user.setPasswordSalt(salt);
        user.setPasswordHash(hash);
        user.setRoleCodes(normalizedRoles);
        user.setExtraPermissions(req.getExtraPermissions() != null
                ? req.getExtraPermissions().stream().map(p -> p.trim().toUpperCase()).toList()
                : List.of());
        user.setAllowedWarehouseIds(req.getAllowedWarehouseIds() != null && !req.getAllowedWarehouseIds().isEmpty()
                ? req.getAllowedWarehouseIds()
                : List.of("*"));
        user.setAllowedOwnerCustomerCodes(req.getAllowedOwnerCustomerCodes() != null && !req.getAllowedOwnerCustomerCodes().isEmpty()
                ? req.getAllowedOwnerCustomerCodes()
                : List.of("*"));
        user.setShiftPolicyCode(req.getShiftPolicyCode() != null ? req.getShiftPolicyCode().trim().toUpperCase() : "FLEX_24X7");
        user.setShiftTimeZone(req.getShiftTimeZone() != null && !req.getShiftTimeZone().isBlank() ? req.getShiftTimeZone() : "Asia/Kolkata");
        user.setEnforceShiftWindow(req.isEnforceShiftWindow());
        user.setAccountStatus("ACTIVE");
        user.setFailedLoginAttempts(0);
        user.setCustomAttributes(req.getCustomAttributes());

        WarehouseUser saved = userRepository.save(user);

        recordAudit(tenantId, saved.getWarehouseId(), "USER_PROVISIONED",
                "SECURITY_ADMIN", saved.getOperatorBadgeCode(), "WAREHOUSE_USER", saved.getUsername(),
                "SECURITY_ADMIN", "ALLOWED", null, null, null,
                Map.ofEntries(Map.entry("roles", normalizedRoles), Map.entry("warehouses", saved.getAllowedWarehouseIds())));

        return saved;
    }

    @Transactional
    public WarehouseUser unlockUserAccount(String username, String unlockedBy) {
        String tenantId = requireTenantId();
        WarehouseUser user = getByUsername(username);
        user.setAccountStatus("ACTIVE");
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        WarehouseUser saved = userRepository.save(user);

        recordAudit(tenantId, saved.getWarehouseId(), "USER_UNLOCKED",
                unlockedBy != null ? unlockedBy : "SECURITY_ADMIN", null, "WAREHOUSE_USER", saved.getUsername(),
                "SECURITY_ADMIN", "ALLOWED", null, null, null, Map.of());
        return saved;
    }

    public List<WarehouseUser> listUsers() {
        return userRepository.findByTenantId(requireTenantId());
    }

    public WarehouseUser getByUsername(String username) {
        String tenantId = requireTenantId();
        return userRepository.findByTenantIdAndUsername(tenantId, username.trim().toLowerCase())
                .orElseThrow(() -> new IllegalArgumentException("Warehouse user not found: " + username));
    }

    // --- Authentication & JWT Token Issuance ---

    @Transactional
    public AuthTokenResponse authenticate(AuthenticateUserRequest req) {
        String tenantId = requireTenantId();
        String loginId = req.getUsername().trim();
        Instant now = Instant.now();

        Optional<WarehouseUser> userOpt = userRepository.findByTenantIdAndUsername(tenantId, loginId.toLowerCase())
                .or(() -> userRepository.findByTenantIdAndOperatorBadgeCode(tenantId, loginId.toUpperCase()));

        if (userOpt.isEmpty()) {
            recordAudit(tenantId, req.getTargetWarehouseId(), "AUTH_LOGIN_FAILED",
                    loginId, loginId, "AUTH_SESSION", loginId, "LOGIN", "DENIED",
                    "Unknown username or operator badge", req.getSourceIpAddress(), req.getDeviceOrStationId(), Map.of());
            throw new IllegalArgumentException("Invalid credentials");
        }

        WarehouseUser user = userOpt.get();

        // 1. Check Account Status & Lockout Timer
        if ("SUSPENDED".equalsIgnoreCase(user.getAccountStatus())) {
            recordAudit(tenantId, req.getTargetWarehouseId(), "AUTH_LOGIN_FAILED",
                    user.getUsername(), user.getOperatorBadgeCode(), "AUTH_SESSION", user.getUsername(), "LOGIN", "DENIED",
                    "Account is SUSPENDED", req.getSourceIpAddress(), req.getDeviceOrStationId(), Map.of());
            throw new IllegalStateException("User account is suspended");
        }

        if ("LOCKED".equalsIgnoreCase(user.getAccountStatus())) {
            if (user.getLockedUntil() != null && now.isAfter(user.getLockedUntil())) {
                user.setAccountStatus("ACTIVE");
                user.setFailedLoginAttempts(0);
                user.setLockedUntil(null);
            } else {
                recordAudit(tenantId, req.getTargetWarehouseId(), "AUTH_LOGIN_FAILED",
                        user.getUsername(), user.getOperatorBadgeCode(), "AUTH_SESSION", user.getUsername(), "LOGIN", "DENIED",
                        "Account is temporarily LOCKED", req.getSourceIpAddress(), req.getDeviceOrStationId(), Map.of());
                throw new IllegalStateException("Account is locked due to repeated failed login attempts");
            }
        }

        // 2. Verify Password Hash
        String computedHash = hashPassword(req.getPassword(), user.getPasswordSalt());
        if (!MessageDigest.isEqual(
                computedHash.getBytes(StandardCharsets.UTF_8),
                user.getPasswordHash().getBytes(StandardCharsets.UTF_8))) {

            int failures = (user.getFailedLoginAttempts() != null ? user.getFailedLoginAttempts() : 0) + 1;
            user.setFailedLoginAttempts(failures);
            if (failures >= MAX_FAILED_ATTEMPTS) {
                user.setAccountStatus("LOCKED");
                user.setLockedUntil(now.plus(30, ChronoUnit.MINUTES));
            }
            userRepository.save(user);

            recordAudit(tenantId, req.getTargetWarehouseId(),
                    failures >= MAX_FAILED_ATTEMPTS ? "ACCOUNT_LOCKED" : "AUTH_LOGIN_FAILED",
                    user.getUsername(), user.getOperatorBadgeCode(), "AUTH_SESSION", user.getUsername(), "LOGIN", "DENIED",
                    "Invalid password (attempt " + failures + ")", req.getSourceIpAddress(), req.getDeviceOrStationId(), Map.of());
            throw new IllegalArgumentException("Invalid credentials");
        }

        // 3. Verify Warehouse Scope if targetWarehouseId provided
        if (req.getTargetWarehouseId() != null && !req.getTargetWarehouseId().isBlank()
                && !isWarehouseAllowed(user, req.getTargetWarehouseId().trim())) {
            recordAudit(tenantId, req.getTargetWarehouseId(), "AUTH_LOGIN_FAILED",
                    user.getUsername(), user.getOperatorBadgeCode(), "WAREHOUSE_ACCESS", req.getTargetWarehouseId(), "LOGIN", "DENIED",
                    "User is not authorized for warehouse " + req.getTargetWarehouseId(),
                    req.getSourceIpAddress(), req.getDeviceOrStationId(), Map.of());
            throw new IllegalStateException("Access denied to warehouse: " + req.getTargetWarehouseId());
        }

        // 4. Verify Active Shift Window if enforceShiftWindow == true
        if (user.isEnforceShiftWindow() && !isWithinAllowedShift(user, now)) {
            recordAudit(tenantId, req.getTargetWarehouseId(), "AUTH_LOGIN_FAILED",
                    user.getUsername(), user.getOperatorBadgeCode(), "SHIFT_WINDOW", user.getShiftPolicyCode(), "LOGIN", "DENIED",
                    "Login attempted outside assigned shift window (" + user.getShiftPolicyCode() + ")",
                    req.getSourceIpAddress(), req.getDeviceOrStationId(), Map.of());
            throw new IllegalStateException("Access denied: outside assigned shift window (" + user.getShiftPolicyCode() + ")");
        }

        // Reset failure counters and issue signed HMAC-SHA256 JWT
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        user.setLastLoginIpOrDevice(req.getDeviceOrStationId() != null ? req.getDeviceOrStationId() : req.getSourceIpAddress());
        userRepository.save(user);

        List<RoleDefinition> activeRoles = roleRepository.findByTenantIdAndRoleCodeInAndActiveTrue(tenantId, user.getRoleCodes());
        Set<String> effectivePerms = resolveEffectivePermissions(user, activeRoles);

        Instant expiresAt = now.plus(jwtTtlHours, ChronoUnit.HOURS);
        String jwtToken = generateSignedJwt(tenantId, user, effectivePerms, now, expiresAt);

        recordAudit(tenantId, req.getTargetWarehouseId(), "AUTH_LOGIN_SUCCESS",
                user.getUsername(), user.getOperatorBadgeCode(), "AUTH_SESSION", user.getUsername(), "LOGIN", "ALLOWED",
                null, req.getSourceIpAddress(), req.getDeviceOrStationId(),
                Map.ofEntries(Map.entry("roles", user.getRoleCodes())));

        return AuthTokenResponse.builder()
                .accessToken(jwtToken)
                .tokenType("Bearer")
                .expiresAt(expiresAt)
                .tenantId(tenantId)
                .username(user.getUsername())
                .fullName(user.getFullName())
                .operatorBadgeCode(user.getOperatorBadgeCode())
                .shiftPolicyCode(user.getShiftPolicyCode())
                .roles(user.getRoleCodes())
                .effectivePermissions(new ArrayList<>(effectivePerms))
                .allowedWarehouseIds(user.getAllowedWarehouseIds())
                .allowedOwnerCustomerCodes(user.getAllowedOwnerCustomerCodes())
                .build();
    }

    // --- Real-Time Granular RBAC, Scope & Approval Limit Authorization ---

    @Transactional
    public AuthorizeActionResponse authorizeAction(AuthorizeActionRequest req) {
        String tenantId = requireTenantId();
        Instant now = Instant.now();
        String perm = req.getRequiredPermission().trim().toUpperCase();

        Optional<WarehouseUser> userOpt = userRepository
                .findByTenantIdAndUsername(tenantId, req.getUsername().trim().toLowerCase())
                .or(() -> userRepository.findByTenantIdAndOperatorBadgeCode(tenantId, req.getUsername().trim().toUpperCase()));

        if (userOpt.isEmpty()) {
            SecurityAuditLog aud = recordAudit(tenantId, req.getWarehouseId(), "ACCESS_DENIED",
                    req.getUsername(), req.getUsername(), req.getTargetResourceType(), req.getTargetResourceId(),
                    perm, "DENIED", "User not found", null, req.getDeviceOrStationId(), Map.of());
            return AuthorizeActionResponse.builder()
                    .authorized(false)
                    .username(req.getUsername())
                    .requiredPermission(perm)
                    .denialReason("User not found in tenant")
                    .auditNumber(aud.getAuditNumber())
                    .build();
        }

        WarehouseUser user = userOpt.get();
        if (!"ACTIVE".equalsIgnoreCase(user.getAccountStatus())) {
            SecurityAuditLog aud = recordAudit(tenantId, req.getWarehouseId(), "ACCESS_DENIED",
                    user.getUsername(), user.getOperatorBadgeCode(), req.getTargetResourceType(), req.getTargetResourceId(),
                    perm, "DENIED", "Account status is " + user.getAccountStatus(), null, req.getDeviceOrStationId(), Map.of());
            return AuthorizeActionResponse.builder()
                    .authorized(false)
                    .username(user.getUsername())
                    .requiredPermission(perm)
                    .denialReason("Account status is " + user.getAccountStatus())
                    .auditNumber(aud.getAuditNumber())
                    .build();
        }

        if (req.getWarehouseId() != null && !req.getWarehouseId().isBlank()
                && !isWarehouseAllowed(user, req.getWarehouseId().trim())) {
            SecurityAuditLog aud = recordAudit(tenantId, req.getWarehouseId(), "ACCESS_DENIED",
                    user.getUsername(), user.getOperatorBadgeCode(), req.getTargetResourceType(), req.getTargetResourceId(),
                    perm, "DENIED", "Warehouse scope denied: " + req.getWarehouseId(), null, req.getDeviceOrStationId(), Map.of());
            return AuthorizeActionResponse.builder()
                    .authorized(false)
                    .username(user.getUsername())
                    .requiredPermission(perm)
                    .denialReason("Warehouse scope denied: " + req.getWarehouseId())
                    .auditNumber(aud.getAuditNumber())
                    .build();
        }

        if (req.getOwnerCustomerCode() != null && !req.getOwnerCustomerCode().isBlank()
                && !isOwnerCustomerAllowed(user, req.getOwnerCustomerCode().trim())) {
            SecurityAuditLog aud = recordAudit(tenantId, req.getWarehouseId(), "ACCESS_DENIED",
                    user.getUsername(), user.getOperatorBadgeCode(), req.getTargetResourceType(), req.getTargetResourceId(),
                    perm, "DENIED", "3PL sub-customer scope denied: " + req.getOwnerCustomerCode(),
                    null, req.getDeviceOrStationId(), Map.of());
            return AuthorizeActionResponse.builder()
                    .authorized(false)
                    .username(user.getUsername())
                    .requiredPermission(perm)
                    .denialReason("3PL sub-customer scope denied: " + req.getOwnerCustomerCode())
                    .auditNumber(aud.getAuditNumber())
                    .build();
        }

        if (user.isEnforceShiftWindow() && !isWithinAllowedShift(user, now)) {
            SecurityAuditLog aud = recordAudit(tenantId, req.getWarehouseId(), "ACCESS_DENIED",
                    user.getUsername(), user.getOperatorBadgeCode(), req.getTargetResourceType(), req.getTargetResourceId(),
                    perm, "DENIED", "Outside assigned shift window: " + user.getShiftPolicyCode(),
                    null, req.getDeviceOrStationId(), Map.of());
            return AuthorizeActionResponse.builder()
                    .authorized(false)
                    .username(user.getUsername())
                    .requiredPermission(perm)
                    .denialReason("Outside assigned shift window: " + user.getShiftPolicyCode())
                    .auditNumber(aud.getAuditNumber())
                    .build();
        }

        List<RoleDefinition> activeRoles = roleRepository.findByTenantIdAndRoleCodeInAndActiveTrue(tenantId, user.getRoleCodes());
        Set<String> effectivePerms = resolveEffectivePermissions(user, activeRoles);

        if (!effectivePerms.contains("*") && !effectivePerms.contains(perm)) {
            SecurityAuditLog aud = recordAudit(tenantId, req.getWarehouseId(), "ACCESS_DENIED",
                    user.getUsername(), user.getOperatorBadgeCode(), req.getTargetResourceType(), req.getTargetResourceId(),
                    perm, "DENIED", "Missing required permission: " + perm, null, req.getDeviceOrStationId(), Map.of());
            return AuthorizeActionResponse.builder()
                    .authorized(false)
                    .username(user.getUsername())
                    .requiredPermission(perm)
                    .denialReason("Missing required permission: " + perm)
                    .auditNumber(aud.getAuditNumber())
                    .build();
        }

        if (req.isRequiresOverridePrivilege()) {
            boolean canOverride = activeRoles.stream().anyMatch(RoleDefinition::isCanOverrideHoldOrValidation);
            if (!canOverride) {
                SecurityAuditLog aud = recordAudit(tenantId, req.getWarehouseId(), "ACCESS_DENIED",
                        user.getUsername(), user.getOperatorBadgeCode(), req.getTargetResourceType(), req.getTargetResourceId(),
                        perm, "DENIED", "User roles do not permit supervisor overrides", null, req.getDeviceOrStationId(), Map.of());
                return AuthorizeActionResponse.builder()
                        .authorized(false)
                        .username(user.getUsername())
                        .requiredPermission(perm)
                        .denialReason("User roles do not permit supervisor overrides")
                        .auditNumber(aud.getAuditNumber())
                        .build();
            }
        }

        if (req.getApprovalAmount() != null && req.getApprovalAmount() > 0.0) {
            double maxAllowed = activeRoles.stream()
                    .mapToDouble(r -> perm.contains("CREDIT")
                            ? (r.getMaxCreditMemoApprovalAmount() != null ? r.getMaxCreditMemoApprovalAmount() : 0.0)
                            : (r.getMaxAdjustmentApprovalValue() != null ? r.getMaxAdjustmentApprovalValue() : 0.0))
                    .max()
                    .orElse(0.0);

            if (req.getApprovalAmount() > maxAllowed + 0.01) {
                String msg = String.format("Requested approval amount %.2f exceeds role limit %.2f",
                        req.getApprovalAmount(), maxAllowed);
                SecurityAuditLog aud = recordAudit(tenantId, req.getWarehouseId(), "ACCESS_DENIED",
                        user.getUsername(), user.getOperatorBadgeCode(), req.getTargetResourceType(), req.getTargetResourceId(),
                        perm, "DENIED", msg, null, req.getDeviceOrStationId(), Map.of());
                return AuthorizeActionResponse.builder()
                        .authorized(false)
                        .username(user.getUsername())
                        .requiredPermission(perm)
                        .denialReason(msg)
                        .auditNumber(aud.getAuditNumber())
                        .build();
            }
        }

        SecurityAuditLog aud = recordAudit(tenantId, req.getWarehouseId(),
                req.isRequiresOverridePrivilege() ? "SUPERVISOR_OVERRIDE" : "ACCESS_GRANTED",
                user.getUsername(), user.getOperatorBadgeCode(), req.getTargetResourceType(), req.getTargetResourceId(),
                perm, "ALLOWED", null, null, req.getDeviceOrStationId(), Map.of());

        return AuthorizeActionResponse.builder()
                .authorized(true)
                .username(user.getUsername())
                .requiredPermission(perm)
                .auditNumber(aud.getAuditNumber())
                .build();
    }

    public List<SecurityAuditLog> listAuditLogs(String outcome, String actorUsername) {
        String tenantId = requireTenantId();
        if (outcome != null && !outcome.isBlank()) {
            return auditRepository.findByTenantIdAndOutcomeOrderByOccurredAtDesc(tenantId, outcome.trim().toUpperCase());
        }
        if (actorUsername != null && !actorUsername.isBlank()) {
            return auditRepository.findByTenantIdAndActorUsernameOrderByOccurredAtDesc(
                    tenantId, actorUsername.trim().toLowerCase());
        }
        return auditRepository.findByTenantIdOrderByOccurredAtDesc(tenantId);
    }

    // --- Internal Security, Shift & JWT Helpers ---

    private RoleDefinition upsertBuiltInRole(
            String tenantId,
            String roleCode,
            String roleName,
            String description,
            List<String> permissions,
            double maxAdjVal,
            double maxCreditVal,
            boolean canOverride) {

        RoleDefinition role = roleRepository.findByTenantIdAndRoleCode(tenantId, roleCode)
                .orElseGet(RoleDefinition::new);
        role.setTenantId(tenantId);
        role.setWarehouseId("ALL");
        role.setRoleCode(roleCode);
        role.setRoleName(roleName);
        role.setDescription(description);
        role.setPermissions(permissions);
        role.setMaxAdjustmentApprovalValue(maxAdjVal);
        role.setMaxCreditMemoApprovalAmount(maxCreditVal);
        role.setCanOverrideHoldOrValidation(canOverride);
        role.setSystemBuiltIn(true);
        role.setActive(true);
        return roleRepository.save(role);
    }

    private Set<String> resolveEffectivePermissions(WarehouseUser user, List<RoleDefinition> activeRoles) {
        Set<String> perms = new LinkedHashSet<>();
        for (RoleDefinition role : activeRoles) {
            if (role.getPermissions() != null) {
                perms.addAll(role.getPermissions());
            }
        }
        if (user.getExtraPermissions() != null) {
            perms.addAll(user.getExtraPermissions());
        }
        return perms;
    }

    private boolean isWarehouseAllowed(WarehouseUser user, String warehouseId) {
        if (user.getAllowedWarehouseIds() == null || user.getAllowedWarehouseIds().isEmpty()) {
            return true;
        }
        return user.getAllowedWarehouseIds().contains("*")
                || user.getAllowedWarehouseIds().stream().anyMatch(w -> w.equalsIgnoreCase(warehouseId));
    }

    private boolean isOwnerCustomerAllowed(WarehouseUser user, String ownerCustomerCode) {
        if (user.getAllowedOwnerCustomerCodes() == null || user.getAllowedOwnerCustomerCodes().isEmpty()) {
            return true;
        }
        return user.getAllowedOwnerCustomerCodes().contains("*")
                || user.getAllowedOwnerCustomerCodes().stream().anyMatch(c -> c.equalsIgnoreCase(ownerCustomerCode));
    }

    private boolean isWithinAllowedShift(WarehouseUser user, Instant now) {
        String policy = user.getShiftPolicyCode() != null ? user.getShiftPolicyCode().toUpperCase() : "FLEX_24X7";
        if ("FLEX_24X7".equals(policy)) {
            return true;
        }
        ZoneId zone = ZoneId.of(user.getShiftTimeZone() != null ? user.getShiftTimeZone() : "Asia/Kolkata");
        LocalTime localTime = ZonedDateTime.ofInstant(now, zone).toLocalTime();

        return switch (policy) {
            case "MORNING_SHIFT" -> !localTime.isBefore(LocalTime.of(6, 0)) && localTime.isBefore(LocalTime.of(14, 30));
            case "AFTERNOON_SHIFT" -> !localTime.isBefore(LocalTime.of(14, 0)) && localTime.isBefore(LocalTime.of(22, 30));
            case "NIGHT_SHIFT" -> !localTime.isBefore(LocalTime.of(22, 0)) || localTime.isBefore(LocalTime.of(6, 30));
            default -> true;
        };
    }

    private String generateSignedJwt(
            String tenantId,
            WarehouseUser user,
            Set<String> effectivePerms,
            Instant issuedAt,
            Instant expiresAt) {
        try {
            Map<String, Object> header = Map.of("alg", "HS256", "typ", "JWT");
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("sub", user.getUsername());
            claims.put("tenantId", tenantId);
            claims.put("badge", user.getOperatorBadgeCode());
            claims.put("roles", user.getRoleCodes());
            claims.put("permissions", new ArrayList<>(effectivePerms));
            claims.put("warehouses", user.getAllowedWarehouseIds());
            claims.put("owners", user.getAllowedOwnerCustomerCodes());
            claims.put("iat", issuedAt.getEpochSecond());
            claims.put("exp", expiresAt.getEpochSecond());

            Base64.Encoder urlEncoder = Base64.getUrlEncoder().withoutPadding();
            String encodedHeader = urlEncoder.encodeToString(objectMapper.writeValueAsBytes(header));
            String encodedPayload = urlEncoder.encodeToString(objectMapper.writeValueAsBytes(claims));
            String signingInput = encodedHeader + "." + encodedPayload;

            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String signature = urlEncoder.encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));

            return signingInput + "." + signature;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed generating JWT access token", ex);
        }
    }

    private SecurityAuditLog recordAudit(
            String tenantId,
            String warehouseId,
            String eventCategory,
            String actorUsername,
            String actorBadge,
            String resourceType,
            String resourceId,
            String requiredPermission,
            String outcome,
            String denialReason,
            String sourceIp,
            String deviceId,
            Map<String, Object> details) {

        SecurityAuditLog log = new SecurityAuditLog();
        log.setTenantId(tenantId);
        log.setWarehouseId(warehouseId != null && !warehouseId.isBlank() ? warehouseId : "ALL");
        log.setAuditNumber("AUD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        log.setOccurredAt(Instant.now());
        log.setEventCategory(eventCategory);
        log.setActorUsername(actorUsername);
        log.setActorOperatorBadge(actorBadge);
        log.setTargetResourceType(resourceType);
        log.setTargetResourceId(resourceId);
        log.setRequiredPermission(requiredPermission);
        log.setOutcome(outcome);
        log.setDenialReason(denialReason);
        log.setSourceIpAddress(sourceIp);
        log.setDeviceOrStationId(deviceId);
        log.setDetails(details);

        SecurityAuditLog saved = auditRepository.save(log);

        if ("DENIED".equals(outcome) || "SUPERVISOR_OVERRIDE".equals(eventCategory)) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "SecurityAuditLog",
                    saved.getId(),
                    "DENIED".equals(outcome) ? "SECURITY_VIOLATION_DETECTED" : "SECURITY_OVERRIDE_AUDITED",
                    TENANT_EVENTS_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", saved.getWarehouseId()),
                            Map.entry("auditNumber", saved.getAuditNumber()),
                            Map.entry("eventCategory", saved.getEventCategory()),
                            Map.entry("actorUsername", safeStr(actorUsername, "UNKNOWN")),
                            Map.entry("requiredPermission", safeStr(requiredPermission, "")),
                            Map.entry("outcome", outcome),
                            Map.entry("denialReason", safeStr(denialReason, ""))
                    )
            );
        }
        return saved;
    }

    private String generateSalt() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private String hashPassword(String rawPassword, String salt) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest((salt + ":" + rawPassword).getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hashed);
        } catch (Exception ex) {
            throw new IllegalStateException("Password hashing failure", ex);
        }
    }

    private String safeStr(String val, String fallback) {
        return (val != null && !val.isBlank()) ? val.trim() : fallback;
    }

    private String requireTenantId() {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("X-Tenant-Id header is required");
        }
        return tenantId;
    }
}
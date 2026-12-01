package com.wms.tenant.security.controller;

import com.wms.common.api.ApiResponse;
import com.wms.tenant.security.dto.AuthTokenResponse;
import com.wms.tenant.security.dto.AuthenticateUserRequest;
import com.wms.tenant.security.dto.AuthorizeActionRequest;
import com.wms.tenant.security.dto.AuthorizeActionResponse;
import com.wms.tenant.security.dto.CreateRoleRequest;
import com.wms.tenant.security.dto.CreateWarehouseUserRequest;
import com.wms.tenant.security.model.RoleDefinition;
import com.wms.tenant.security.model.SecurityAuditLog;
import com.wms.tenant.security.model.WarehouseUser;
import com.wms.tenant.security.service.SecurityRbacService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/tenants/security")
@RequiredArgsConstructor
public class SecurityRbacController {

    private final SecurityRbacService securityService;

    // --- RBAC Roles ---
    @PostMapping("/roles/bootstrap")
    public ResponseEntity<ApiResponse<List<RoleDefinition>>> bootstrapRoles() {
        return ResponseEntity.ok(ApiResponse.ok(
                securityService.bootstrapStandardRoles(), "Standard WMS RBAC roles initialized"));
    }

    @PostMapping("/roles")
    public ResponseEntity<ApiResponse<RoleDefinition>> createRole(@Valid @RequestBody CreateRoleRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                securityService.createRole(request), "Custom RBAC role created"));
    }

    @GetMapping("/roles")
    public ResponseEntity<ApiResponse<List<RoleDefinition>>> listRoles() {
        return ResponseEntity.ok(ApiResponse.ok(
                securityService.listRoles(), "RBAC roles retrieved"));
    }

    // --- Warehouse Users & Shift Scopes ---
    @PostMapping("/users")
    public ResponseEntity<ApiResponse<WarehouseUser>> createUser(@Valid @RequestBody CreateWarehouseUserRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                securityService.createUser(request), "Warehouse user provisioned"));
    }

    @GetMapping("/users")
    public ResponseEntity<ApiResponse<List<WarehouseUser>>> listUsers() {
        return ResponseEntity.ok(ApiResponse.ok(
                securityService.listUsers(), "Warehouse users retrieved"));
    }

    @GetMapping("/users/{username}")
    public ResponseEntity<ApiResponse<WarehouseUser>> getUser(@PathVariable String username) {
        return ResponseEntity.ok(ApiResponse.ok(
                securityService.getByUsername(username), "Warehouse user retrieved"));
    }

    @PostMapping("/users/{username}/unlock")
    public ResponseEntity<ApiResponse<WarehouseUser>> unlockUser(
            @PathVariable String username,
            @RequestBody(required = false) Map<String, String> body) {
        String unlockedBy = body != null ? body.getOrDefault("unlockedBy", "SECURITY_ADMIN") : "SECURITY_ADMIN";
        return ResponseEntity.ok(ApiResponse.ok(
                securityService.unlockUserAccount(username, unlockedBy), "User account unlocked"));
    }

    // --- Authentication, Authorization & Audit Trail ---
    @PostMapping("/auth/login")
    public ResponseEntity<ApiResponse<AuthTokenResponse>> login(@Valid @RequestBody AuthenticateUserRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                securityService.authenticate(request), "Authentication successful"));
    }

    @PostMapping("/auth/authorize")
    public ResponseEntity<ApiResponse<AuthorizeActionResponse>> authorize(
            @Valid @RequestBody AuthorizeActionRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                securityService.authorizeAction(request), "RBAC authorization evaluated"));
    }

    @GetMapping("/audit-logs")
    public ResponseEntity<ApiResponse<List<SecurityAuditLog>>> listAuditLogs(
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String actorUsername) {
        return ResponseEntity.ok(ApiResponse.ok(
                securityService.listAuditLogs(outcome, actorUsername), "Security audit logs retrieved"));
    }
}
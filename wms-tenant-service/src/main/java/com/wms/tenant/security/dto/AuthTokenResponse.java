package com.wms.tenant.security.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthTokenResponse {

    private String accessToken;
    private String tokenType;
    private Instant expiresAt;

    private String tenantId;
    private String username;
    private String fullName;
    private String operatorBadgeCode;
    private String shiftPolicyCode;

    private List<String> roles;
    private List<String> effectivePermissions;
    private List<String> allowedWarehouseIds;
    private List<String> allowedOwnerCustomerCodes;
}
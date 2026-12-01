package com.wms.tenant.security.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class CreateWarehouseUserRequest {

    @NotBlank
    private String username;

    @NotBlank
    private String fullName;

    @NotBlank
    private String password;

    private String email;
    private String phoneNumber;
    private String operatorBadgeCode;

    @NotEmpty
    private List<String> roleCodes;

    private List<String> extraPermissions;
    private List<String> allowedWarehouseIds;       // Defaults to ["*"] if omitted
    private List<String> allowedOwnerCustomerCodes; // Defaults to ["*"] if omitted

    // FLEX_24X7 | MORNING_SHIFT | AFTERNOON_SHIFT | NIGHT_SHIFT
    private String shiftPolicyCode = "FLEX_24X7";
    private String shiftTimeZone = "Asia/Kolkata";
    private boolean enforceShiftWindow = false;

    private Map<String, Object> customAttributes;
}
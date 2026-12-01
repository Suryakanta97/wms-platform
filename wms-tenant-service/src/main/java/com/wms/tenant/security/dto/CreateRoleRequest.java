package com.wms.tenant.security.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class CreateRoleRequest {

    @NotBlank
    private String roleCode;

    @NotBlank
    private String roleName;

    private String description;

    @NotEmpty
    private List<String> permissions;

    private Double maxAdjustmentApprovalValue = 0.0;
    private Double maxCreditMemoApprovalAmount = 0.0;
    private boolean canOverrideHoldOrValidation = false;

    private Map<String, Object> customAttributes;
}
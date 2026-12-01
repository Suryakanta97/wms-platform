package com.wms.tenant.security.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AuthorizeActionRequest {

    @NotBlank
    private String username;

    @NotBlank
    private String requiredPermission;

    private String warehouseId;
    private String ownerCustomerCode;
    private String targetResourceType;
    private String targetResourceId;

    // Optional monetary value to check against role approval limits (e.g., adjustment or credit memo value)
    private Double approvalAmount;
    private boolean requiresOverridePrivilege = false;
    private String deviceOrStationId;
}
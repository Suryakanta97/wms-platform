package com.wms.tenant.security.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AuthenticateUserRequest {

    @NotBlank
    private String username;                   // Accepts username OR operatorBadgeCode

    @NotBlank
    private String password;

    private String targetWarehouseId;
    private String deviceOrStationId;
    private String sourceIpAddress;
}
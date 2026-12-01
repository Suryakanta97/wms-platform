package com.wms.tenant.security.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthorizeActionResponse {

    private boolean authorized;
    private String username;
    private String requiredPermission;
    private String denialReason;
    private String auditNumber;
}
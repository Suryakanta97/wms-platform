package com.wms.analytics.ops.dto;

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
public class PlatformHealthMatrixDto {

    private String platformName;
    private String overallStatus;              // HEALTHY | DEGRADED | CRITICAL
    private Instant checkedAt;

    private int totalServicesChecked;
    private int healthyServicesCount;
    private long pendingDlqMessagesCount;

    private List<ServiceNodeHealth> services;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ServiceNodeHealth {
        private String serviceName;
        private int port;
        private String baseUrl;
        private String status;                 // UP | DOWN
        private long responseTimeMs;
        private String detail;
    }
}
package com.wms.order.wave.dto;

import lombok.Data;

@Data
public class WaveReleaseRequest {
    private String operatorId = "WAVE_SUPERVISOR";
    private String stagingDockCode;            // Optional override at release time
}
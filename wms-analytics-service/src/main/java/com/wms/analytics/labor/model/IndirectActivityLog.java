package com.wms.analytics.labor.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IndirectActivityLog {

    // SAFETY_BRIEFING | 5S_HOUSEKEEPING | EQUIPMENT_CHARGING | SYSTEM_DOWNTIME | TRAINING
    private String activityCode;
    private String remarks;
    private Instant startedAt;
    private Instant endedAt;
    private Long durationMinutes;
}
package com.wms.analytics.labor.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "shift_roster_assignments")
@CompoundIndex(name = "idx_tenant_wh_roster_no", def = "{'tenantId': 1, 'warehouseId': 1, 'rosterNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_shift_date_op", def = "{'tenantId': 1, 'warehouseId': 1, 'shiftDate': 1, 'operatorId': 1}")
@CompoundIndex(name = "idx_tenant_wh_roster_status", def = "{'tenantId': 1, 'warehouseId': 1, 'status': 1}")
public class ShiftRosterAssignment extends TenantAwareDocument {

    @NotBlank
    private String rosterNumber;               // e.g., RST-2026-8F12A09B

    @NotNull
    private LocalDate shiftDate;

    // MORNING_SHIFT | AFTERNOON_SHIFT | NIGHT_SHIFT | GENERAL_SHIFT
    @NotBlank
    private String shiftCode;

    @NotBlank
    private String operatorId;                 // Matches OperatorProductivityMetric.operatorId (e.g., OP_PICK_01)

    private String operatorName;

    // Primary Assigned Operational Area & Zone
    @NotBlank
    private String assignedFunctionalArea;

    private String assignedZoneCode;
    private String equipmentType = "ALL";
    private String supervisorId;

    // Scheduled Window
    @NotNull
    private Instant scheduledStartAt;

    @NotNull
    private Instant scheduledEndAt;

    // Live Attendance & Time-Tracking State
    private Instant clockedInAt;
    private Long lateClockInMinutes = 0L;
    private Instant activeBreakStartedAt;
    private Long totalBreakMinutes = 0L;

    private Instant activeIndirectStartedAt;
    private String activeIndirectCode;
    private Long totalIndirectMinutes = 0L;
    private List<IndirectActivityLog> indirectLogs = new ArrayList<>();

    private Instant clockedOutAt;
    private Long totalClockedMinutes = 0L;
    private Long netProductiveDirectMinutes = 0L;

    // Post-Shift Engineered Performance & Incentive Evaluation
    private Double unitsProcessedInShift = 0.0;
    private Long tasksCompletedInShift = 0L;
    private Long errorsInShift = 0L;
    private Double actualUnitsPerHour = 0.0;
    private Double targetUnitsPerHour = 0.0;
    private Double laborEfficiencyPct = 0.0;

    // STANDARD | BRONZE | SILVER | GOLD | BELOW_STANDARD
    private String incentiveTier;
    private Double baseWageAmount = 0.0;
    private Double earnedIncentiveBonus = 0.0;
    private Double totalLaborCost = 0.0;
    private Double unitLaborCost = 0.0;
    private String currency = "INR";

    // SCHEDULED -> CLOCKED_IN -> ON_BREAK -> INDIRECT_TASK -> CLOCKED_OUT | ABSENT
    private String status;

    private String remarks;
    private Map<String, Object> customAttributes;
}
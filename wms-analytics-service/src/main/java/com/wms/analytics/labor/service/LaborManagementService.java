package com.wms.analytics.labor.service;

import com.wms.analytics.kpi.client.CrossServiceSnapshotClient;
import com.wms.analytics.kpi.client.CrossServiceSnapshotClient.SnapshotRow;
import com.wms.analytics.kpi.model.OperatorProductivityMetric;
import com.wms.analytics.kpi.repository.OperatorProductivityRepository;
import com.wms.analytics.labor.dto.ScheduleShiftRosterRequest;
import com.wms.analytics.labor.dto.ShiftCapacityForecastDto;
import com.wms.analytics.labor.dto.ShiftCapacityForecastDto.AreaWorkloadSummary;
import com.wms.analytics.labor.model.EngineeredLaborStandard;
import com.wms.analytics.labor.model.IndirectActivityLog;
import com.wms.analytics.labor.model.ShiftRosterAssignment;
import com.wms.analytics.labor.repository.EngineeredLaborStandardRepository;
import com.wms.analytics.labor.repository.ShiftRosterRepository;
import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LaborManagementService {

    private static final String LABOR_TOPIC = "wms.analytics.billing";
    private static final List<String> ACTIVE_SHIFT_STATUSES =
            List.of("SCHEDULED", "CLOCKED_IN", "ON_BREAK", "INDIRECT_TASK");

    private final EngineeredLaborStandardRepository standardRepository;
    private final ShiftRosterRepository rosterRepository;
    private final OperatorProductivityRepository productivityRepository;
    private final CrossServiceSnapshotClient snapshotClient;
    private final OutboxPublisher outboxPublisher;

    // --- Engineered Labor Standards ---

    @Transactional
    public EngineeredLaborStandard saveLaborStandard(EngineeredLaborStandard standard) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String area = standard.getFunctionalArea().trim().toUpperCase();
        String equip = (standard.getEquipmentType() != null && !standard.getEquipmentType().isBlank())
                ? standard.getEquipmentType().trim().toUpperCase()
                : "ALL";

        EngineeredLaborStandard entity = standardRepository
                .findByTenantIdAndWarehouseIdAndFunctionalAreaAndEquipmentType(tenantId, warehouseId, area, equip)
                .orElseGet(EngineeredLaborStandard::new);

        entity.setTenantId(tenantId);
        entity.setWarehouseId(warehouseId);
        entity.setStandardCode(standard.getStandardCode() != null && !standard.getStandardCode().isBlank()
                ? standard.getStandardCode().trim().toUpperCase()
                : "STD-" + area + "-" + equip);
        entity.setFunctionalArea(area);
        entity.setEquipmentType(equip);
        entity.setDescription(standard.getDescription());
        entity.setTargetUnitsPerHour(standard.getTargetUnitsPerHour());
        entity.setTargetTasksPerHour(standard.getTargetTasksPerHour());
        entity.setPfdAllowancePct(standard.getPfdAllowancePct() != null ? standard.getPfdAllowancePct() : 12.0);
        entity.setCurrency(standard.getCurrency() != null ? standard.getCurrency() : "INR");
        entity.setBaseHourlyWage(standard.getBaseHourlyWage() != null ? standard.getBaseHourlyWage() : 180.0);
        entity.setSilverThresholdPct(standard.getSilverThresholdPct() != null ? standard.getSilverThresholdPct() : 105.0);
        entity.setSilverBonusPerHour(standard.getSilverBonusPerHour() != null ? standard.getSilverBonusPerHour() : 25.0);
        entity.setGoldThresholdPct(standard.getGoldThresholdPct() != null ? standard.getGoldThresholdPct() : 120.0);
        entity.setGoldBonusPerHour(standard.getGoldBonusPerHour() != null ? standard.getGoldBonusPerHour() : 55.0);
        entity.setErrorPenaltyPerIncident(standard.getErrorPenaltyPerIncident() != null ? standard.getErrorPenaltyPerIncident() : 50.0);
        entity.setActive(true);
        entity.setCustomAttributes(standard.getCustomAttributes());

        return standardRepository.save(entity);
    }

    public List<EngineeredLaborStandard> listStandards() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return standardRepository.findByTenantIdAndWarehouseIdAndActiveTrue(tenantId, warehouseId);
    }

    // --- Shift Roster Scheduling & Attendance Lifecycle ---

    @Transactional
    public ShiftRosterAssignment scheduleRoster(ScheduleShiftRosterRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        if (!req.getScheduledEndAt().isAfter(req.getScheduledStartAt())) {
            throw new IllegalArgumentException("scheduledEndAt must be after scheduledStartAt");
        }

        String rosterNo = (req.getRosterNumber() != null && !req.getRosterNumber().isBlank())
                ? req.getRosterNumber().trim().toUpperCase()
                : "RST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        rosterRepository.findByTenantIdAndWarehouseIdAndRosterNumber(tenantId, warehouseId, rosterNo)
                .ifPresent(dup -> {
                    throw new IllegalArgumentException("Shift roster already exists: " + rosterNo);
                });

        ShiftRosterAssignment roster = new ShiftRosterAssignment();
        roster.setTenantId(tenantId);
        roster.setWarehouseId(warehouseId);
        roster.setRosterNumber(rosterNo);
        roster.setShiftDate(req.getShiftDate());
        roster.setShiftCode(req.getShiftCode().trim().toUpperCase());
        roster.setOperatorId(req.getOperatorId().trim());
        roster.setOperatorName(req.getOperatorName());
        roster.setAssignedFunctionalArea(req.getAssignedFunctionalArea().trim().toUpperCase());
        roster.setAssignedZoneCode(req.getAssignedZoneCode());
        roster.setEquipmentType(req.getEquipmentType() != null && !req.getEquipmentType().isBlank()
                ? req.getEquipmentType().trim().toUpperCase()
                : "ALL");
        roster.setSupervisorId(req.getSupervisorId());
        roster.setScheduledStartAt(req.getScheduledStartAt());
        roster.setScheduledEndAt(req.getScheduledEndAt());
        roster.setStatus("SCHEDULED");
        roster.setRemarks(req.getRemarks());
        roster.setCustomAttributes(req.getCustomAttributes());

        return rosterRepository.save(roster);
    }

    @Transactional
    public ShiftRosterAssignment clockIn(String rosterNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        ShiftRosterAssignment roster = getByRosterNumber(rosterNumber);
        if (!"SCHEDULED".equals(roster.getStatus())) {
            throw new IllegalStateException("Operator must be SCHEDULED to clock in. Current: " + roster.getStatus());
        }

        Instant now = Instant.now();
        long lateMins = now.isAfter(roster.getScheduledStartAt())
                ? Duration.between(roster.getScheduledStartAt(), now).toMinutes()
                : 0L;

        roster.setClockedInAt(now);
        roster.setLateClockInMinutes(lateMins);
        roster.setStatus("CLOCKED_IN");

        ShiftRosterAssignment saved = rosterRepository.save(roster);

        outboxPublisher.recordEvent(
                tenantId,
                "ShiftRosterAssignment",
                saved.getId(),
                "OPERATOR_SHIFT_CLOCKED_IN",
                LABOR_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("rosterNumber", saved.getRosterNumber()),
                        Map.entry("operatorId", saved.getOperatorId()),
                        Map.entry("shiftCode", saved.getShiftCode()),
                        Map.entry("assignedFunctionalArea", saved.getAssignedFunctionalArea()),
                        Map.entry("lateClockInMinutes", lateMins)
                )
        );
        return saved;
    }

    @Transactional
    public ShiftRosterAssignment toggleBreak(String rosterNumber, boolean startBreak) {
        ShiftRosterAssignment roster = getByRosterNumber(rosterNumber);
        Instant now = Instant.now();

        if (startBreak) {
            if (!"CLOCKED_IN".equals(roster.getStatus())) {
                throw new IllegalStateException("Operator must be CLOCKED_IN to start a break. Current: " + roster.getStatus());
            }
            roster.setActiveBreakStartedAt(now);
            roster.setStatus("ON_BREAK");
        } else {
            if (!"ON_BREAK".equals(roster.getStatus())) {
                throw new IllegalStateException("Operator is not currently ON_BREAK");
            }
            long breakDuration = roster.getActiveBreakStartedAt() != null
                    ? Math.max(1L, Duration.between(roster.getActiveBreakStartedAt(), now).toMinutes())
                    : 0L;
            roster.setTotalBreakMinutes((roster.getTotalBreakMinutes() != null ? roster.getTotalBreakMinutes() : 0L) + breakDuration);
            roster.setActiveBreakStartedAt(null);
            roster.setStatus("CLOCKED_IN");
        }
        return rosterRepository.save(roster);
    }

    @Transactional
    public ShiftRosterAssignment toggleIndirectActivity(
            String rosterNumber, boolean startIndirect, String activityCode, String remarks) {

        ShiftRosterAssignment roster = getByRosterNumber(rosterNumber);
        Instant now = Instant.now();

        if (startIndirect) {
            if (!"CLOCKED_IN".equals(roster.getStatus())) {
                throw new IllegalStateException("Operator must be CLOCKED_IN to start indirect task. Current: " + roster.getStatus());
            }
            roster.setActiveIndirectStartedAt(now);
            roster.setActiveIndirectCode(activityCode != null && !activityCode.isBlank()
                    ? activityCode.trim().toUpperCase()
                    : "GENERAL_INDIRECT");
            roster.setRemarks(remarks);
            roster.setStatus("INDIRECT_TASK");
        } else {
            if (!"INDIRECT_TASK".equals(roster.getStatus())) {
                throw new IllegalStateException("Operator is not currently on an INDIRECT_TASK");
            }
            long duration = roster.getActiveIndirectStartedAt() != null
                    ? Math.max(1L, Duration.between(roster.getActiveIndirectStartedAt(), now).toMinutes())
                    : 0L;

            roster.getIndirectLogs().add(IndirectActivityLog.builder()
                    .activityCode(roster.getActiveIndirectCode())
                    .remarks(remarks)
                    .startedAt(roster.getActiveIndirectStartedAt())
                    .endedAt(now)
                    .durationMinutes(duration)
                    .build());

            roster.setTotalIndirectMinutes((roster.getTotalIndirectMinutes() != null ? roster.getTotalIndirectMinutes() : 0L) + duration);
            roster.setActiveIndirectStartedAt(null);
            roster.setActiveIndirectCode(null);
            roster.setStatus("CLOCKED_IN");
        }
        return rosterRepository.save(roster);
    }

    /**
     * Clocks the operator out (or re-evaluates an already clocked-in/out shift),
     * computes net productive hours, matches actual units/tasks from OperatorProductivityMetric,
     * and calculates Engineered Labor Efficiency % & Incentive Bonus.
     */
    @Transactional
    public ShiftRosterAssignment clockOutAndEvaluate(String rosterNumber, boolean closeShift) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        ShiftRosterAssignment roster = getByRosterNumber(rosterNumber);
        if ("SCHEDULED".equals(roster.getStatus()) || "ABSENT".equals(roster.getStatus())) {
            throw new IllegalStateException("Cannot evaluate shift that has not clocked in: " + roster.getStatus());
        }

        Instant now = Instant.now();
        Instant effectiveEnd = (roster.getClockedOutAt() != null) ? roster.getClockedOutAt() : now;

        // Close any open break or indirect timer if clocking out
        if (closeShift) {
            if ("ON_BREAK".equals(roster.getStatus()) && roster.getActiveBreakStartedAt() != null) {
                long brk = Math.max(1L, Duration.between(roster.getActiveBreakStartedAt(), now).toMinutes());
                roster.setTotalBreakMinutes(roster.getTotalBreakMinutes() + brk);
                roster.setActiveBreakStartedAt(null);
            }
            if ("INDIRECT_TASK".equals(roster.getStatus()) && roster.getActiveIndirectStartedAt() != null) {
                long ind = Math.max(1L, Duration.between(roster.getActiveIndirectStartedAt(), now).toMinutes());
                roster.getIndirectLogs().add(IndirectActivityLog.builder()
                        .activityCode(roster.getActiveIndirectCode())
                        .startedAt(roster.getActiveIndirectStartedAt())
                        .endedAt(now)
                        .durationMinutes(ind)
                        .build());
                roster.setTotalIndirectMinutes(roster.getTotalIndirectMinutes() + ind);
                roster.setActiveIndirectStartedAt(null);
                roster.setActiveIndirectCode(null);
            }
            roster.setClockedOutAt(now);
            roster.setStatus("CLOCKED_OUT");
            effectiveEnd = now;
        }

        long totalClockedMins = Math.max(1L, Duration.between(roster.getClockedInAt(), effectiveEnd).toMinutes());
        long breakMins = roster.getTotalBreakMinutes() != null ? roster.getTotalBreakMinutes() : 0L;
        long indirectMins = roster.getTotalIndirectMinutes() != null ? roster.getTotalIndirectMinutes() : 0L;
        long netDirectMins = Math.max(1L, totalClockedMins - breakMins - indirectMins);

        roster.setTotalClockedMinutes(totalClockedMins);
        roster.setNetProductiveDirectMinutes(netDirectMins);

        // Fetch operator's throughput from Module 28 OperatorProductivityMetric on shiftDate
        List<OperatorProductivityMetric> dayMetrics = productivityRepository
                .findByTenantIdAndWarehouseIdAndMetricDateOrderByUnitsProcessedDesc(
                        tenantId, warehouseId, roster.getShiftDate())
                .stream()
                .filter(m -> roster.getOperatorId().equalsIgnoreCase(m.getOperatorId()))
                .toList();

        double totalUnits = dayMetrics.stream().mapToDouble(OperatorProductivityMetric::getUnitsProcessed).sum();
        long totalTasks = dayMetrics.stream().mapToLong(OperatorProductivityMetric::getTasksOrScansCompleted).sum();
        long totalErrors = dayMetrics.stream().mapToLong(OperatorProductivityMetric::getExceptionsOrErrorsCount).sum();

        EngineeredLaborStandard std = resolveLaborStandard(
                tenantId, warehouseId, roster.getAssignedFunctionalArea(), roster.getEquipmentType());

        double directHours = netDirectMins / 60.0;
        double paidHours = Math.max(0.0, (totalClockedMins - breakMins) / 60.0);

        double actualUph = round2(totalUnits / directHours);
        double targetUph = std.getTargetUnitsPerHour();
        double efficiencyPct = targetUph > 0.0 ? round2((actualUph / targetUph) * 100.0) : 100.0;

        double baseWage = round2(paidHours * std.getBaseHourlyWage());
        double rawBonus = 0.0;
        String tier;

        if (efficiencyPct >= std.getGoldThresholdPct()) {
            tier = "GOLD";
            rawBonus = directHours * std.getGoldBonusPerHour();
        } else if (efficiencyPct >= std.getSilverThresholdPct()) {
            tier = "SILVER";
            rawBonus = directHours * std.getSilverBonusPerHour();
        } else if (efficiencyPct >= 95.0) {
            tier = "STANDARD";
        } else {
            tier = "BELOW_STANDARD";
        }

        double penalty = totalErrors * (std.getErrorPenaltyPerIncident() != null ? std.getErrorPenaltyPerIncident() : 0.0);
        double netBonus = Math.max(0.0, round2(rawBonus - penalty));
        double totalCost = round2(baseWage + netBonus);
        double unitCost = totalUnits > 0.0 ? round2(totalCost / totalUnits) : totalCost;

        roster.setUnitsProcessedInShift(round3(totalUnits));
        roster.setTasksCompletedInShift(totalTasks);
        roster.setErrorsInShift(totalErrors);
        roster.setActualUnitsPerHour(actualUph);
        roster.setTargetUnitsPerHour(targetUph);
        roster.setLaborEfficiencyPct(efficiencyPct);
        roster.setIncentiveTier(tier);
        roster.setBaseWageAmount(baseWage);
        roster.setEarnedIncentiveBonus(netBonus);
        roster.setTotalLaborCost(totalCost);
        roster.setUnitLaborCost(unitCost);
        roster.setCurrency(std.getCurrency());

        ShiftRosterAssignment saved = rosterRepository.save(roster);

        if (closeShift) {
            outboxPublisher.recordEvent(
                    tenantId,
                    "ShiftRosterAssignment",
                    saved.getId(),
                    "SHIFT_COMPLETED_EVALUATED",
                    LABOR_TOPIC,
                    Map.ofEntries(
                            Map.entry("tenantId", tenantId),
                            Map.entry("warehouseId", warehouseId),
                            Map.entry("rosterNumber", saved.getRosterNumber()),
                            Map.entry("operatorId", saved.getOperatorId()),
                            Map.entry("assignedFunctionalArea", saved.getAssignedFunctionalArea()),
                            Map.entry("netProductiveDirectMinutes", netDirectMins),
                            Map.entry("unitsProcessedInShift", saved.getUnitsProcessedInShift()),
                            Map.entry("laborEfficiencyPct", saved.getLaborEfficiencyPct()),
                            Map.entry("incentiveTier", saved.getIncentiveTier()),
                            Map.entry("totalLaborCost", saved.getTotalLaborCost())
                    )
            );
        }
        return saved;
    }

    // --- Real-Time Shift Capacity & Backlog Staffing Forecaster ---

    public ShiftCapacityForecastDto buildShiftCapacityForecast() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        List<ShiftRosterAssignment> todayRosters = rosterRepository
                .findByTenantIdAndWarehouseIdAndShiftDate(tenantId, warehouseId, today);

        int scheduledTotal = todayRosters.size();
        int activeClockedIn = 0;
        int onBreakOrIndirect = 0;
        double remainingShiftHours = 0.0;
        Instant now = Instant.now();

        for (ShiftRosterAssignment r : todayRosters) {
            if ("CLOCKED_IN".equals(r.getStatus())) {
                activeClockedIn++;
                if (r.getScheduledEndAt().isAfter(now)) {
                    remainingShiftHours += Duration.between(now, r.getScheduledEndAt()).toMinutes() / 60.0;
                }
            } else if ("ON_BREAK".equals(r.getStatus()) || "INDIRECT_TASK".equals(r.getStatus())) {
                onBreakOrIndirect++;
            }
        }

        // Fetch live floor backlog counts
        int openPutaway = countOpen(snapshotClient.fetchPutawayTasks(tenantId, warehouseId), Set.of("COMPLETED", "CANCELLED"));
        int openReplenish = countOpen(snapshotClient.fetchReplenishmentTasks(tenantId, warehouseId), Set.of("COMPLETED", "CANCELLED"));
        int openPick = countOpen(snapshotClient.fetchPickTasks(tenantId, warehouseId), Set.of("COMPLETED", "SHORT_PICKED", "CANCELLED"));
        int openPack = countOpen(snapshotClient.fetchPackSessions(tenantId, warehouseId), Set.of("PACKED_AND_SEALED", "CANCELLED"));
        int openCycleCounts = countOpen(snapshotClient.fetchCycleCounts(tenantId, warehouseId), Set.of("APPROVED_AND_POSTED", "CANCELLED"));
        int openRmas = countOpen(snapshotClient.fetchRmas(tenantId, warehouseId), Set.of("CLOSED", "CANCELLED"));

        List<AreaWorkloadSummary> breakdown = new ArrayList<>();
        breakdown.add(buildAreaSummary(tenantId, warehouseId, "PUTAWAY", openPutaway, todayRosters));
        breakdown.add(buildAreaSummary(tenantId, warehouseId, "REPLENISHMENT", openReplenish, todayRosters));
        breakdown.add(buildAreaSummary(tenantId, warehouseId, "PICKING", openPick, todayRosters));
        breakdown.add(buildAreaSummary(tenantId, warehouseId, "PACKING", openPack, todayRosters));
        breakdown.add(buildAreaSummary(tenantId, warehouseId, "INVENTORY_AUDIT", openCycleCounts, todayRosters));
        breakdown.add(buildAreaSummary(tenantId, warehouseId, "RETURNS", openRmas, todayRosters));

        double totalBacklogHours = breakdown.stream().mapToDouble(AreaWorkloadSummary::getEstimatedBacklogHours).sum();
        boolean anyShortStaffed = breakdown.stream().anyMatch(a -> "SHORT_STAFFED".equals(a.getStatus()));
        String overallStatus = anyShortStaffed
                ? "UNDERSTAFFED_CRITICAL"
                : (remainingShiftHours > totalBacklogHours + 2.0 ? "SURPLUS_CAPACITY" : "BALANCED");

        return ShiftCapacityForecastDto.builder()
                .tenantId(tenantId)
                .warehouseId(warehouseId)
                .forecastDate(today)
                .generatedAt(now)
                .totalScheduledOperators(scheduledTotal)
                .activeClockedInOperators(activeClockedIn)
                .operatorsOnBreakOrIndirect(onBreakOrIndirect)
                .totalEstimatedBacklogHours(round2(totalBacklogHours))
                .totalRemainingShiftCapacityHours(round2(remainingShiftHours))
                .overallStaffingStatus(overallStatus)
                .areaBreakdown(breakdown)
                .build();
    }

    public ShiftRosterAssignment getByRosterNumber(String rosterNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return rosterRepository.findByTenantIdAndWarehouseIdAndRosterNumber(
                        tenantId, warehouseId, rosterNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Shift roster not found: " + rosterNumber));
    }

    public List<ShiftRosterAssignment> listRosters(LocalDate date, String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return rosterRepository.findByTenantIdAndWarehouseIdAndStatus(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        LocalDate targetDate = date != null ? date : LocalDate.now(ZoneOffset.UTC);
        return rosterRepository.findByTenantIdAndWarehouseIdAndShiftDate(tenantId, warehouseId, targetDate);
    }

    // --- Internal Helpers ---

    private AreaWorkloadSummary buildAreaSummary(
            String tenantId,
            String warehouseId,
            String area,
            int openTasks,
            List<ShiftRosterAssignment> todayRosters) {

        EngineeredLaborStandard std = resolveLaborStandard(tenantId, warehouseId, area, "ALL");
        double targetTph = std.getTargetTasksPerHour() > 0.0 ? std.getTargetTasksPerHour() : 15.0;
        double estHours = openTasks / targetTph;

        int activeInArea = (int) todayRosters.stream()
                .filter(r -> area.equalsIgnoreCase(r.getAssignedFunctionalArea()))
                .filter(r -> ACTIVE_SHIFT_STATUSES.contains(r.getStatus()) && !"SCHEDULED".equals(r.getStatus()))
                .count();

        // Target clearing open backlog within a 4-hour operational window
        int recommended = openTasks > 0 ? Math.max(1, (int) Math.ceil(estHours / 4.0)) : 0;
        int variance = activeInArea - recommended;
        String status = variance < 0 ? "SHORT_STAFFED" : (variance > 1 ? "SURPLUS" : "BALANCED");

        return AreaWorkloadSummary.builder()
                .functionalArea(area)
                .openBacklogTasks(openTasks)
                .targetTasksPerHour(targetTph)
                .estimatedBacklogHours(round2(estHours))
                .clockedInOperators(activeInArea)
                .recommendedOperators(recommended)
                .staffingVariance(variance)
                .status(status)
                .build();
    }

    private EngineeredLaborStandard resolveLaborStandard(
            String tenantId, String warehouseId, String area, String equipmentType) {

        Optional<EngineeredLaborStandard> exact = standardRepository
                .findByTenantIdAndWarehouseIdAndFunctionalAreaAndEquipmentType(tenantId, warehouseId, area, equipmentType);
        if (exact.isPresent() && exact.get().isActive()) {
            return exact.get();
        }

        Optional<EngineeredLaborStandard> areaDefault = standardRepository
                .findByTenantIdAndWarehouseIdAndFunctionalAreaAndEquipmentType(tenantId, warehouseId, area, "ALL");
        if (areaDefault.isPresent() && areaDefault.get().isActive()) {
            return areaDefault.get();
        }

        EngineeredLaborStandard fallback = new EngineeredLaborStandard();
        fallback.setFunctionalArea(area);
        fallback.setTargetUnitsPerHour(60.0);
        fallback.setTargetTasksPerHour(15.0);
        fallback.setBaseHourlyWage(180.0);
        fallback.setSilverThresholdPct(105.0);
        fallback.setSilverBonusPerHour(25.0);
        fallback.setGoldThresholdPct(120.0);
        fallback.setGoldBonusPerHour(55.0);
        fallback.setErrorPenaltyPerIncident(50.0);
        fallback.setCurrency("INR");
        return fallback;
    }

    private int countOpen(List<SnapshotRow> rows, Collection<String> closedStatuses) {
        int count = 0;
        for (SnapshotRow row : rows) {
            Object stObj = row.get("status");
            String st = stObj != null ? String.valueOf(stObj).toUpperCase() : "";
            if (!closedStatuses.contains(st)) {
                count++;
            }
        }
        return count;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}
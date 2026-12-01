package com.wms.analytics.labor.controller;

import com.wms.analytics.labor.dto.ScheduleShiftRosterRequest;
import com.wms.analytics.labor.dto.ShiftCapacityForecastDto;
import com.wms.analytics.labor.model.EngineeredLaborStandard;
import com.wms.analytics.labor.model.ShiftRosterAssignment;
import com.wms.analytics.labor.service.LaborManagementService;
import com.wms.common.api.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/analytics/labor")
@RequiredArgsConstructor
public class LaborManagementController {

    private final LaborManagementService laborService;

    // --- Engineered Labor Standards ---
    @PostMapping("/standards")
    public ResponseEntity<ApiResponse<EngineeredLaborStandard>> saveStandard(
            @Valid @RequestBody EngineeredLaborStandard standard) {
        return ResponseEntity.ok(ApiResponse.ok(
                laborService.saveLaborStandard(standard), "Engineered labor standard saved"));
    }

    @GetMapping("/standards")
    public ResponseEntity<ApiResponse<List<EngineeredLaborStandard>>> listStandards() {
        return ResponseEntity.ok(ApiResponse.ok(
                laborService.listStandards(), "Engineered labor standards retrieved"));
    }

    // --- Shift Roster Scheduling & Attendance ---
    @PostMapping("/rosters")
    public ResponseEntity<ApiResponse<ShiftRosterAssignment>> scheduleRoster(
            @Valid @RequestBody ScheduleShiftRosterRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                laborService.scheduleRoster(request), "Operator shift roster scheduled"));
    }

    @GetMapping("/rosters")
    public ResponseEntity<ApiResponse<List<ShiftRosterAssignment>>> listRosters(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(
                laborService.listRosters(date, status), "Shift rosters retrieved"));
    }

    @GetMapping("/rosters/{rosterNumber}")
    public ResponseEntity<ApiResponse<ShiftRosterAssignment>> getRoster(@PathVariable String rosterNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                laborService.getByRosterNumber(rosterNumber), "Shift roster retrieved"));
    }

    @PostMapping("/rosters/{rosterNumber}/clock-in")
    public ResponseEntity<ApiResponse<ShiftRosterAssignment>> clockIn(@PathVariable String rosterNumber) {
        return ResponseEntity.ok(ApiResponse.ok(
                laborService.clockIn(rosterNumber), "Operator clocked in for shift"));
    }

    @PostMapping("/rosters/{rosterNumber}/break")
    public ResponseEntity<ApiResponse<ShiftRosterAssignment>> toggleBreak(
            @PathVariable String rosterNumber,
            @RequestBody Map<String, Object> body) {
        boolean start = body.get("startBreak") == null || Boolean.parseBoolean(String.valueOf(body.get("startBreak")));
        return ResponseEntity.ok(ApiResponse.ok(
                laborService.toggleBreak(rosterNumber, start),
                start ? "Operator break started" : "Operator returned from break"));
    }

    @PostMapping("/rosters/{rosterNumber}/indirect")
    public ResponseEntity<ApiResponse<ShiftRosterAssignment>> toggleIndirect(
            @PathVariable String rosterNumber,
            @RequestBody Map<String, Object> body) {
        boolean start = body.get("startIndirect") == null || Boolean.parseBoolean(String.valueOf(body.get("startIndirect")));
        String activityCode = body.get("activityCode") != null ? String.valueOf(body.get("activityCode")) : "GENERAL_INDIRECT";
        String remarks = body.get("remarks") != null ? String.valueOf(body.get("remarks")) : null;
        return ResponseEntity.ok(ApiResponse.ok(
                laborService.toggleIndirectActivity(rosterNumber, start, activityCode, remarks),
                start ? "Indirect task timer started" : "Indirect task timer stopped"));
    }

    @PostMapping("/rosters/{rosterNumber}/clock-out")
    public ResponseEntity<ApiResponse<ShiftRosterAssignment>> clockOutAndEvaluate(
            @PathVariable String rosterNumber,
            @RequestParam(defaultValue = "true") boolean closeShift) {
        return ResponseEntity.ok(ApiResponse.ok(
                laborService.clockOutAndEvaluate(rosterNumber, closeShift),
                "Shift evaluated and engineered efficiency & incentive bonus calculated"));
    }

    // --- Real-Time Shift Capacity & Backlog Staffing Forecast ---
    @GetMapping("/forecast/capacity")
    public ResponseEntity<ApiResponse<ShiftCapacityForecastDto>> capacityForecast() {
        return ResponseEntity.ok(ApiResponse.ok(
                laborService.buildShiftCapacityForecast(),
                "Real-time shift labor capacity and backlog forecast retrieved"));
    }
}
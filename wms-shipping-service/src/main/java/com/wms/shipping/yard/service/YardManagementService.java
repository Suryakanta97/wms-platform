package com.wms.shipping.yard.service;

import com.wms.common.outbox.OutboxPublisher;
import com.wms.common.tenant.TenantContext;
import com.wms.shipping.dispatch.model.ShipmentDispatch;
import com.wms.shipping.dispatch.repository.ShipmentDispatchRepository;
import com.wms.shipping.load.dto.AssignVehicleAndDockRequest;
import com.wms.shipping.load.service.TruckLoadService;
import com.wms.shipping.yard.dto.AssignYardOrDockRequest;
import com.wms.shipping.yard.dto.GateCheckInRequest;
import com.wms.shipping.yard.dto.GateCheckOutRequest;
import com.wms.shipping.yard.dto.RegisterYardLocationRequest;
import com.wms.shipping.yard.dto.ScheduleDockAppointmentRequest;
import com.wms.shipping.yard.dto.YardOverviewBoardDto;
import com.wms.shipping.yard.model.DockAppointment;
import com.wms.shipping.yard.model.YardJockeyMoveTask;
import com.wms.shipping.yard.model.YardLocation;
import com.wms.shipping.yard.repository.DockAppointmentRepository;
import com.wms.shipping.yard.repository.YardJockeyMoveTaskRepository;
import com.wms.shipping.yard.repository.YardLocationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class YardManagementService {

    private static final String OUTBOUND_SHIPPING_TOPIC = "wms.outbound.shipping";
    private static final List<String> ACTIVE_APPOINTMENT_STATUSES =
            List.of("SCHEDULED", "CHECKED_IN_YARD", "SPOTTED_AT_DOCK", "WORK_COMPLETED");

    private final YardLocationRepository yardLocationRepository;
    private final DockAppointmentRepository appointmentRepository;
    private final YardJockeyMoveTaskRepository jockeyMoveRepository;
    private final TruckLoadService truckLoadService;
    private final ShipmentDispatchRepository dispatchRepository;
    private final OutboxPublisher outboxPublisher;

    // --- Yard Locations & Dock Doors ---

    @Transactional
    public YardLocation registerYardLocation(RegisterYardLocationRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        String code = req.getYardLocationCode().trim().toUpperCase();
        yardLocationRepository.findByWarehouseIdAndYardLocationCode(warehouseId, code)
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Yard/Dock location already exists in warehouse " + warehouseId + ": " + code);
                });

        YardLocation loc = new YardLocation();
        loc.setTenantId(tenantId);
        loc.setWarehouseId(warehouseId);
        loc.setYardLocationCode(code);
        loc.setLocationName(req.getLocationName().trim());
        loc.setLocationCategory(req.getLocationCategory().trim().toUpperCase());
        loc.setDockDirection(req.getDockDirection() != null ? req.getDockDirection().trim().toUpperCase() : "DUAL");
        loc.setReeferPowerAvailable(req.isReeferPowerAvailable());
        loc.setMaxVehicleLengthFeet(req.getMaxVehicleLengthFeet() != null ? req.getMaxVehicleLengthFeet() : 53.0);
        loc.setOperationalStatus("AVAILABLE");
        loc.setCustomAttributes(req.getCustomAttributes());

        return yardLocationRepository.save(loc);
    }

    @Transactional
    public YardLocation updateYardLocationMaintenance(String yardLocationCode, String operationalStatus, String reason) {
        String warehouseId = requireWarehouseId();
        YardLocation loc = getYardLocation(warehouseId, yardLocationCode);
        String newStatus = operationalStatus.trim().toUpperCase();
        if ("AVAILABLE".equals(newStatus)) {
            clearOccupancy(loc);
        } else {
            loc.setOperationalStatus(newStatus);
            loc.setMaintenanceReason(reason);
        }
        return yardLocationRepository.save(loc);
    }

    public List<YardLocation> listYardLocations() {
        return yardLocationRepository.findByWarehouseId(requireWarehouseId());
    }

    // --- Dock Appointment Scheduling ---

    @Transactional
    public DockAppointment scheduleAppointment(ScheduleDockAppointmentRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        if (!req.getScheduledEndAt().isAfter(req.getScheduledStartAt())) {
            throw new IllegalArgumentException("scheduledEndAt must be after scheduledStartAt");
        }

        String aptNumber = (req.getAppointmentNumber() != null && !req.getAppointmentNumber().isBlank())
                ? req.getAppointmentNumber().trim().toUpperCase()
                : "APT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        appointmentRepository.findByTenantIdAndWarehouseIdAndAppointmentNumber(tenantId, warehouseId, aptNumber)
                .ifPresent(dup -> {
                    throw new IllegalArgumentException("Dock appointment already exists: " + aptNumber);
                });

        String dockDoor = null;
        if (req.getScheduledDockDoorCode() != null && !req.getScheduledDockDoorCode().isBlank()) {
            dockDoor = req.getScheduledDockDoorCode().trim().toUpperCase();
            YardLocation dock = getYardLocation(warehouseId, dockDoor);
            if (!"DOCK_DOOR".equalsIgnoreCase(dock.getLocationCategory())) {
                throw new IllegalArgumentException(dockDoor + " is not a DOCK_DOOR");
            }
            if ("MAINTENANCE".equalsIgnoreCase(dock.getOperationalStatus())) {
                throw new IllegalStateException("Dock door " + dockDoor + " is currently under MAINTENANCE");
            }
            ensureNoDockScheduleConflict(warehouseId, dockDoor, req.getScheduledStartAt(), req.getScheduledEndAt(), null);
        }

        DockAppointment apt = new DockAppointment();
        apt.setTenantId(tenantId);
        apt.setWarehouseId(warehouseId);
        apt.setAppointmentNumber(aptNumber);
        apt.setAppointmentType(req.getAppointmentType().trim().toUpperCase());
        apt.setOwnerCustomerCode(req.getOwnerCustomerCode());
        apt.setAsnNumber(req.getAsnNumber());
        apt.setRmaNumber(req.getRmaNumber());
        apt.setLoadNumber(req.getLoadNumber());
        apt.setShipmentNumber(req.getShipmentNumber());
        apt.setCarrierCode(req.getCarrierCode().trim().toUpperCase());
        apt.setTransporterName(req.getTransporterName());
        apt.setVehicleNumber(req.getVehicleNumber() != null ? req.getVehicleNumber().trim().toUpperCase() : null);
        apt.setTrailerNumber(req.getTrailerNumber() != null ? req.getTrailerNumber().trim().toUpperCase() : null);
        apt.setVehicleType(req.getVehicleType() != null ? req.getVehicleType().trim().toUpperCase() : "32FT_MXL");
        apt.setDriverName(req.getDriverName());
        apt.setDriverPhone(req.getDriverPhone());
        apt.setDriverLicenseNumber(req.getDriverLicenseNumber());
        apt.setScheduledDockDoorCode(dockDoor);
        apt.setScheduledStartAt(req.getScheduledStartAt());
        apt.setScheduledEndAt(req.getScheduledEndAt());
        apt.setGracePeriodMinutes(req.getGracePeriodMinutes() != null ? req.getGracePeriodMinutes() : 30);
        apt.setFreeDwellMinutes(req.getFreeDwellMinutes() != null ? req.getFreeDwellMinutes() : 120);
        apt.setStatus("SCHEDULED");
        apt.setRemarks(req.getRemarks());
        apt.setCustomAttributes(req.getCustomAttributes());

        DockAppointment saved = appointmentRepository.save(apt);

        outboxPublisher.recordEvent(
                tenantId,
                "DockAppointment",
                saved.getId(),
                "DOCK_APPOINTMENT_SCHEDULED",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("appointmentNumber", saved.getAppointmentNumber()),
                        Map.entry("appointmentType", saved.getAppointmentType()),
                        Map.entry("carrierCode", saved.getCarrierCode()),
                        Map.entry("scheduledDockDoorCode", safeStr(saved.getScheduledDockDoorCode(), "UNASSIGNED")),
                        Map.entry("scheduledStartAt", saved.getScheduledStartAt().toString()),
                        Map.entry("loadNumber", safeStr(saved.getLoadNumber(), "")),
                        Map.entry("asnNumber", safeStr(saved.getAsnNumber(), ""))
                )
        );
        return saved;
    }

    // --- Security Gate Check-In ---

    @Transactional
    public DockAppointment gateCheckIn(String appointmentNumber, GateCheckInRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        DockAppointment apt = getByAppointmentNumber(appointmentNumber);
        if (!"SCHEDULED".equals(apt.getStatus())) {
            throw new IllegalStateException("Appointment must be SCHEDULED for gate check-in. Current: " + apt.getStatus());
        }

        Instant now = Instant.now();
        String vehicleNo = req.getVehicleNumber().trim().toUpperCase();
        String trailerNo = (req.getTrailerNumber() != null && !req.getTrailerNumber().isBlank())
                ? req.getTrailerNumber().trim().toUpperCase()
                : vehicleNo;

        apt.setVehicleNumber(vehicleNo);
        apt.setTrailerNumber(trailerNo);
        if (req.getDriverName() != null && !req.getDriverName().isBlank()) apt.setDriverName(req.getDriverName().trim());
        if (req.getDriverPhone() != null && !req.getDriverPhone().isBlank()) apt.setDriverPhone(req.getDriverPhone().trim());
        if (req.getDriverLicenseNumber() != null && !req.getDriverLicenseNumber().isBlank()) {
            apt.setDriverLicenseNumber(req.getDriverLicenseNumber().trim());
        }
        if (req.getInboundSealNumber() != null && !req.getInboundSealNumber().isBlank()) {
            apt.setInboundSealNumber(req.getInboundSealNumber().trim());
        }
        if (req.getRemarks() != null) {
            apt.setRemarks(req.getRemarks());
        }

        // Compute late arrival beyond scheduledStartAt + gracePeriodMinutes
        Instant graceCutoff = apt.getScheduledStartAt().plus(Duration.ofMinutes(
                apt.getGracePeriodMinutes() != null ? apt.getGracePeriodMinutes() : 30));
        long lateMins = now.isAfter(graceCutoff) ? Duration.between(graceCutoff, now).toMinutes() : 0L;
        apt.setLateArrivalMinutes(lateMins);
        apt.setCheckedInAt(now);
        apt.setGateInPassNumber("GIN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());

        // Determine initial yard placement: direct to scheduled dock door if free, else an available yard slot
        YardLocation targetLoc = null;
        if (req.isSpotDirectlyToDockIfFree()
                && apt.getScheduledDockDoorCode() != null && !apt.getScheduledDockDoorCode().isBlank()) {
            Optional<YardLocation> scheduledDockOpt = yardLocationRepository
                    .findByWarehouseIdAndYardLocationCode(warehouseId, apt.getScheduledDockDoorCode());
            if (scheduledDockOpt.isPresent() && "AVAILABLE".equalsIgnoreCase(scheduledDockOpt.get().getOperationalStatus())) {
                targetLoc = scheduledDockOpt.get();
            }
        }

        if (targetLoc == null) {
            if (req.getPreferredYardLocationCode() != null && !req.getPreferredYardLocationCode().isBlank()) {
                YardLocation pref = getYardLocation(warehouseId, req.getPreferredYardLocationCode());
                if (!"AVAILABLE".equalsIgnoreCase(pref.getOperationalStatus())) {
                    throw new IllegalStateException("Preferred yard slot is not AVAILABLE: " + pref.getYardLocationCode());
                }
                targetLoc = pref;
            } else {
                targetLoc = yardLocationRepository
                        .findByWarehouseIdAndLocationCategoryAndOperationalStatus(
                                warehouseId, "YARD_PARKING_SLOT", "AVAILABLE")
                        .stream()
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException(
                                "No AVAILABLE yard parking slots or dock doors in warehouse " + warehouseId));
            }
        }

        occupyYardLocation(targetLoc, tenantId, apt, now);
        yardLocationRepository.save(targetLoc);

        apt.setCurrentYardLocationCode(targetLoc.getYardLocationCode());
        if ("DOCK_DOOR".equalsIgnoreCase(targetLoc.getLocationCategory())) {
            apt.setSpottedAtDockAt(now);
            apt.setStatus("SPOTTED_AT_DOCK");
            syncOutboundLoadIfApplicable(apt, targetLoc.getYardLocationCode(), req.getGateOperatorId());
        } else {
            apt.setStatus("CHECKED_IN_YARD");
        }

        DockAppointment saved = appointmentRepository.save(apt);

        outboxPublisher.recordEvent(
                tenantId,
                "DockAppointment",
                saved.getId(),
                "YARD_GATE_CHECKED_IN",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("appointmentNumber", saved.getAppointmentNumber()),
                        Map.entry("gateInPassNumber", saved.getGateInPassNumber()),
                        Map.entry("vehicleNumber", saved.getVehicleNumber()),
                        Map.entry("currentYardLocationCode", saved.getCurrentYardLocationCode()),
                        Map.entry("status", saved.getStatus()),
                        Map.entry("lateArrivalMinutes", saved.getLateArrivalMinutes())
                )
        );
        return saved;
    }

    // --- Yard Jockey Move: Spot Trailer to Dock Door or Pull Back to Yard ---

    @Transactional
    public DockAppointment moveTrailerInYard(String appointmentNumber, AssignYardOrDockRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        DockAppointment apt = getByAppointmentNumber(appointmentNumber);
        if ("CHECKED_OUT".equals(apt.getStatus()) || "CANCELLED".equals(apt.getStatus())
                || "SCHEDULED".equals(apt.getStatus())) {
            throw new IllegalStateException("Cannot move trailer in yard for appointment status: " + apt.getStatus());
        }

        String targetCode = req.getTargetYardLocationCode().trim().toUpperCase();
        YardLocation targetLoc = getYardLocation(warehouseId, targetCode);
        if (!"AVAILABLE".equalsIgnoreCase(targetLoc.getOperationalStatus())) {
            throw new IllegalStateException(String.format(
                    "Target yard/dock location %s is currently %s (occupied by %s)",
                    targetCode, targetLoc.getOperationalStatus(), safeStr(targetLoc.getOccupiedByVehicleNumber(), "N/A")
            ));
        }

        Instant now = Instant.now();
        String previousCode = apt.getCurrentYardLocationCode();
        if (previousCode != null && !previousCode.isBlank()) {
            yardLocationRepository.findByWarehouseIdAndYardLocationCode(warehouseId, previousCode)
                    .ifPresent(prevLoc -> {
                        clearOccupancy(prevLoc);
                        yardLocationRepository.save(prevLoc);
                    });
        }

        occupyYardLocation(targetLoc, tenantId, apt, now);
        yardLocationRepository.save(targetLoc);

        boolean isDock = "DOCK_DOOR".equalsIgnoreCase(targetLoc.getLocationCategory());
        String moveType = isDock ? "SPOT_TO_DOCK" : "PULL_FROM_DOCK";

        // Record completed YardJockeyMoveTask for yard hostler productivity & audit trail
        YardJockeyMoveTask moveTask = new YardJockeyMoveTask();
        moveTask.setTenantId(tenantId);
        moveTask.setWarehouseId(warehouseId);
        moveTask.setMoveTaskNumber("YJM-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        moveTask.setMoveType(moveType);
        moveTask.setAppointmentNumber(apt.getAppointmentNumber());
        moveTask.setVehicleNumber(apt.getVehicleNumber());
        moveTask.setTrailerNumber(apt.getTrailerNumber());
        moveTask.setFromYardLocationCode(safeStr(previousCode, "GATE_IN"));
        moveTask.setToYardLocationCode(targetCode);
        moveTask.setPriority("HIGH");
        moveTask.setAssignedJockeyId(req.getAssignedJockeyId() != null ? req.getAssignedJockeyId() : req.getOperatorId());
        moveTask.setRequestedAt(now);
        moveTask.setCompletedAt(now);
        moveTask.setStatus("COMPLETED");
        jockeyMoveRepository.save(moveTask);

        apt.setCurrentYardLocationCode(targetCode);
        if (isDock) {
            apt.setScheduledDockDoorCode(targetCode);
            apt.setSpottedAtDockAt(now);
            apt.setStatus("SPOTTED_AT_DOCK");
            syncOutboundLoadIfApplicable(apt, targetCode, req.getOperatorId());
        } else {
            apt.setStatus("CHECKED_IN_YARD");
        }
        if (req.getRemarks() != null) {
            apt.setRemarks(req.getRemarks());
        }

        DockAppointment saved = appointmentRepository.save(apt);

        outboxPublisher.recordEvent(
                tenantId,
                "DockAppointment",
                saved.getId(),
                isDock ? "TRAILER_SPOTTED_AT_DOCK" : "TRAILER_PULLED_TO_YARD",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("appointmentNumber", saved.getAppointmentNumber()),
                        Map.entry("moveTaskNumber", moveTask.getMoveTaskNumber()),
                        Map.entry("vehicleNumber", safeStr(saved.getVehicleNumber(), "")),
                        Map.entry("fromLocationCode", moveTask.getFromYardLocationCode()),
                        Map.entry("toLocationCode", targetCode),
                        Map.entry("status", saved.getStatus())
                )
        );
        return saved;
    }

    @Transactional
    public DockAppointment markDockWorkCompleted(String appointmentNumber) {
        DockAppointment apt = getByAppointmentNumber(appointmentNumber);
        if ("CHECKED_OUT".equals(apt.getStatus()) || "CANCELLED".equals(apt.getStatus())) {
            return apt;
        }
        apt.setWorkCompletedAt(Instant.now());
        apt.setStatus("WORK_COMPLETED");
        return appointmentRepository.save(apt);
    }

    // --- Security Gate Check-Out & Dwell / Detention Calculation ---

    @Transactional
    public DockAppointment gateCheckOut(String appointmentNumber, GateCheckOutRequest req) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();

        DockAppointment apt = getByAppointmentNumber(appointmentNumber);
        if ("CHECKED_OUT".equals(apt.getStatus())) {
            return apt;
        }
        if ("SCHEDULED".equals(apt.getStatus()) || "CANCELLED".equals(apt.getStatus())) {
            throw new IllegalStateException("Cannot gate-out appointment in status: " + apt.getStatus());
        }

        // For outbound appointments linked to a ShipmentDispatch, verify shipment is DISPATCHED
        String gateOutPass = "GOUT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        if (apt.getShipmentNumber() != null && !apt.getShipmentNumber().isBlank()) {
            Optional<ShipmentDispatch> dispOpt = dispatchRepository
                    .findByTenantIdAndWarehouseIdAndShipmentNumber(tenantId, warehouseId, apt.getShipmentNumber());
            if (dispOpt.isPresent()) {
                ShipmentDispatch disp = dispOpt.get();
                if (!"DISPATCHED".equalsIgnoreCase(disp.getStatus())) {
                    throw new IllegalStateException(
                            "Gate-Out blocked: linked ShipmentDispatch " + disp.getShipmentNumber()
                                    + " is not DISPATCHED yet (status: " + disp.getStatus() + ")");
                }
                if (disp.getGateOutPassNumber() != null && !disp.getGateOutPassNumber().isBlank()) {
                    gateOutPass = disp.getGateOutPassNumber();
                }
            }
        }

        // Free occupied dock door or yard parking slot
        if (apt.getCurrentYardLocationCode() != null && !apt.getCurrentYardLocationCode().isBlank()) {
            yardLocationRepository.findByWarehouseIdAndYardLocationCode(warehouseId, apt.getCurrentYardLocationCode())
                    .ifPresent(loc -> {
                        clearOccupancy(loc);
                        yardLocationRepository.save(loc);
                    });
        }

        Instant now = Instant.now();
        long dwellMins = apt.getCheckedInAt() != null
                ? Math.max(1L, Duration.between(apt.getCheckedInAt(), now).toMinutes())
                : 0L;
        long freeWindow = apt.getFreeDwellMinutes() != null ? apt.getFreeDwellMinutes() : 120L;
        long detentionMins = Math.max(0L, dwellMins - freeWindow);

        if (req.getOutboundSealNumber() != null && !req.getOutboundSealNumber().isBlank()) {
            apt.setOutboundSealNumber(req.getOutboundSealNumber().trim());
        }
        if (req.getRemarks() != null) {
            apt.setRemarks(req.getRemarks());
        }
        apt.setGateOutPassNumber(gateOutPass);
        apt.setCheckedOutAt(now);
        apt.setTotalDwellMinutes(dwellMins);
        apt.setDetentionChargeableMinutes(detentionMins);
        apt.setCurrentYardLocationCode(null);
        apt.setStatus("CHECKED_OUT");

        DockAppointment saved = appointmentRepository.save(apt);

        outboxPublisher.recordEvent(
                tenantId,
                "DockAppointment",
                saved.getId(),
                "YARD_GATE_CHECKED_OUT",
                OUTBOUND_SHIPPING_TOPIC,
                Map.ofEntries(
                        Map.entry("tenantId", tenantId),
                        Map.entry("warehouseId", warehouseId),
                        Map.entry("appointmentNumber", saved.getAppointmentNumber()),
                        Map.entry("gateOutPassNumber", gateOutPass),
                        Map.entry("vehicleNumber", safeStr(saved.getVehicleNumber(), "")),
                        Map.entry("totalDwellMinutes", dwellMins),
                        Map.entry("detentionChargeableMinutes", detentionMins),
                        Map.entry("checkedOutBy", req.getGateOperatorId())
                )
        );
        return saved;
    }

    @Transactional
    public DockAppointment cancelAppointment(String appointmentNumber, String reason) {
        String warehouseId = requireWarehouseId();
        DockAppointment apt = getByAppointmentNumber(appointmentNumber);
        if ("CHECKED_OUT".equals(apt.getStatus())) {
            throw new IllegalStateException("Cannot cancel an already CHECKED_OUT appointment");
        }
        if (apt.getCurrentYardLocationCode() != null && !apt.getCurrentYardLocationCode().isBlank()) {
            yardLocationRepository.findByWarehouseIdAndYardLocationCode(warehouseId, apt.getCurrentYardLocationCode())
                    .ifPresent(loc -> {
                        clearOccupancy(loc);
                        yardLocationRepository.save(loc);
                    });
        }
        apt.setCurrentYardLocationCode(null);
        apt.setStatus("CANCELLED");
        apt.setRemarks(reason != null && !reason.isBlank() ? reason : "Cancelled");
        return appointmentRepository.save(apt);
    }

    // --- Real-Time Yard & Dock Control Tower Board ---

    public YardOverviewBoardDto buildYardOverviewBoard() {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        Instant now = Instant.now();

        List<YardLocation> locations = yardLocationRepository.findByWarehouseId(warehouseId);
        int totalDocks = 0;
        int availDocks = 0;
        int occDocks = 0;
        int totalSlots = 0;
        int availSlots = 0;
        int occSlots = 0;

        for (YardLocation loc : locations) {
            boolean isAvailable = "AVAILABLE".equalsIgnoreCase(loc.getOperationalStatus());
            boolean isOccupied = "OCCUPIED".equalsIgnoreCase(loc.getOperationalStatus());
            if ("DOCK_DOOR".equalsIgnoreCase(loc.getLocationCategory())) {
                totalDocks++;
                if (isAvailable) availDocks++;
                if (isOccupied) occDocks++;
            } else {
                totalSlots++;
                if (isAvailable) availSlots++;
                if (isOccupied) occSlots++;
            }
        }

        List<DockAppointment> activeAppointments = appointmentRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId)
                .stream()
                .filter(a -> ACTIVE_APPOINTMENT_STATUSES.contains(a.getStatus()))
                .toList();

        int scheduledCount = 0;
        int waitingInYardCount = 0;
        int atDockCount = 0;
        int detentionAlerts = 0;

        for (DockAppointment apt : activeAppointments) {
            if ("SCHEDULED".equals(apt.getStatus())) scheduledCount++;
            if ("CHECKED_IN_YARD".equals(apt.getStatus())) waitingInYardCount++;
            if ("SPOTTED_AT_DOCK".equals(apt.getStatus()) || "WORK_COMPLETED".equals(apt.getStatus())) atDockCount++;

            if (apt.getCheckedInAt() != null) {
                long liveDwell = Duration.between(apt.getCheckedInAt(), now).toMinutes();
                long freeWindow = apt.getFreeDwellMinutes() != null ? apt.getFreeDwellMinutes() : 120L;
                if (liveDwell > freeWindow) {
                    detentionAlerts++;
                }
            }
        }

        return YardOverviewBoardDto.builder()
                .warehouseId(warehouseId)
                .generatedAt(now)
                .totalDockDoors(totalDocks)
                .availableDockDoors(availDocks)
                .occupiedDockDoors(occDocks)
                .totalYardParkingSlots(totalSlots)
                .availableYardParkingSlots(availSlots)
                .occupiedYardParkingSlots(occSlots)
                .scheduledAppointmentsCount(scheduledCount)
                .trailersInYardWaitingCount(waitingInYardCount)
                .trailersSpottedAtDockCount(atDockCount)
                .detentionAlertCount(detentionAlerts)
                .yardLocations(locations)
                .activeAppointments(activeAppointments)
                .build();
    }

    public DockAppointment getByAppointmentNumber(String appointmentNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        return appointmentRepository.findByTenantIdAndWarehouseIdAndAppointmentNumber(
                        tenantId, warehouseId, appointmentNumber.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Dock appointment not found: " + appointmentNumber));
    }

    public List<DockAppointment> listAppointments(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return appointmentRepository.findByTenantIdAndWarehouseIdAndStatus(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        return appointmentRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    public List<YardJockeyMoveTask> listJockeyMoves(String status) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        if (status != null && !status.isBlank()) {
            return jockeyMoveRepository.findByTenantIdAndWarehouseIdAndStatus(
                    tenantId, warehouseId, status.trim().toUpperCase());
        }
        return jockeyMoveRepository.findByTenantIdAndWarehouseId(tenantId, warehouseId);
    }

    // --- Event Consumer Hooks ---

    @Transactional
    public void onOutboundShipmentDispatched(String loadNumber, String shipmentNumber, String sealNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        appointmentRepository
                .findFirstByTenantIdAndWarehouseIdAndLoadNumberAndStatusInOrderByCreatedAtDesc(
                        tenantId, warehouseId, loadNumber, ACTIVE_APPOINTMENT_STATUSES)
                .ifPresent(apt -> {
                    apt.setShipmentNumber(shipmentNumber);
                    if (sealNumber != null && !sealNumber.isBlank()) {
                        apt.setOutboundSealNumber(sealNumber);
                    }
                    apt.setWorkCompletedAt(Instant.now());
                    apt.setStatus("WORK_COMPLETED");
                    appointmentRepository.save(apt);
                });
    }

    @Transactional
    public void onInboundGrnCompleted(String asnNumber) {
        String tenantId = TenantContext.getTenantId();
        String warehouseId = requireWarehouseId();
        appointmentRepository
                .findFirstByTenantIdAndWarehouseIdAndAsnNumberAndStatusInOrderByCreatedAtDesc(
                        tenantId, warehouseId, asnNumber, ACTIVE_APPOINTMENT_STATUSES)
                .ifPresent(apt -> {
                    apt.setWorkCompletedAt(Instant.now());
                    apt.setStatus("WORK_COMPLETED");
                    appointmentRepository.save(apt);
                });
    }

    // --- Internal Helpers ---

    private void syncOutboundLoadIfApplicable(DockAppointment apt, String dockDoorCode, String operatorId) {
        if (apt.getLoadNumber() == null || apt.getLoadNumber().isBlank()) {
            return;
        }
        try {
            AssignVehicleAndDockRequest loadDockReq = new AssignVehicleAndDockRequest();
            loadDockReq.setVehicleNumber(safeStr(apt.getVehicleNumber(), "TRUCK-YARD"));
            loadDockReq.setVehicleType(apt.getVehicleType());
            loadDockReq.setCarrierCode(apt.getCarrierCode());
            loadDockReq.setTransporterName(apt.getTransporterName());
            loadDockReq.setDriverName(safeStr(apt.getDriverName(), "Assigned Driver"));
            loadDockReq.setDriverPhone(apt.getDriverPhone());
            loadDockReq.setDriverLicenseNumber(apt.getDriverLicenseNumber());
            loadDockReq.setOutboundDockDoorCode(dockDoorCode);
            loadDockReq.setOutboundGateEntryNumber(apt.getGateInPassNumber());
            loadDockReq.setOperatorId(operatorId);

            truckLoadService.assignVehicleAndDock(apt.getLoadNumber(), loadDockReq);
        } catch (Exception ex) {
            log.warn("Unable to auto-sync TruckLoad {} upon spotting at dock {}: {}",
                    apt.getLoadNumber(), dockDoorCode, ex.getMessage());
        }
    }

    private void ensureNoDockScheduleConflict(
            String warehouseId, String dockDoorCode, Instant startAt, Instant endAt, String excludeAptId) {

        List<DockAppointment> existing = appointmentRepository
                .findByWarehouseIdAndScheduledDockDoorCodeAndStatusIn(
                        warehouseId, dockDoorCode, ACTIVE_APPOINTMENT_STATUSES);

        for (DockAppointment apt : existing) {
            if (excludeAptId != null && excludeAptId.equals(apt.getId())) {
                continue;
            }
            boolean overlaps = startAt.isBefore(apt.getScheduledEndAt()) && endAt.isAfter(apt.getScheduledStartAt());
            if (overlaps) {
                throw new IllegalStateException(String.format(
                        "Dock door %s is already booked from %s to %s under appointment %s",
                        dockDoorCode, apt.getScheduledStartAt(), apt.getScheduledEndAt(), apt.getAppointmentNumber()
                ));
            }
        }
    }

    private void occupyYardLocation(YardLocation loc, String tenantId, DockAppointment apt, Instant now) {
        loc.setOperationalStatus("OCCUPIED");
        loc.setOccupiedByTenantId(tenantId);
        loc.setOccupiedByAppointmentNumber(apt.getAppointmentNumber());
        loc.setOccupiedByVehicleNumber(apt.getVehicleNumber());
        loc.setOccupiedByTrailerNumber(apt.getTrailerNumber());
        loc.setOccupiedByLoadOrAsnNumber(
                apt.getLoadNumber() != null ? apt.getLoadNumber() : safeStr(apt.getAsnNumber(), apt.getRmaNumber()));
        loc.setOccupiedSince(now);
    }

    private void clearOccupancy(YardLocation loc) {
        loc.setOperationalStatus("AVAILABLE");
        loc.setOccupiedByTenantId(null);
        loc.setOccupiedByAppointmentNumber(null);
        loc.setOccupiedByVehicleNumber(null);
        loc.setOccupiedByTrailerNumber(null);
        loc.setOccupiedByLoadOrAsnNumber(null);
        loc.setOccupiedSince(null);
        loc.setMaintenanceReason(null);
    }

    private YardLocation getYardLocation(String warehouseId, String code) {
        return yardLocationRepository.findByWarehouseIdAndYardLocationCode(warehouseId, code.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Yard/Dock location not found in warehouse " + warehouseId + ": " + code));
    }

    private String safeStr(String val, String fallback) {
        return (val != null && !val.isBlank() && !"null".equalsIgnoreCase(val)) ? val.trim() : fallback;
    }

    private String requireWarehouseId() {
        String wh = TenantContext.getWarehouseId();
        if (wh == null || wh.isBlank()) {
            throw new IllegalArgumentException("X-Warehouse-Id header is required");
        }
        return wh;
    }
}
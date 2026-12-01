package com.wms.shipping.yard.dto;

import com.wms.shipping.yard.model.DockAppointment;
import com.wms.shipping.yard.model.YardLocation;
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
public class YardOverviewBoardDto {

    private String warehouseId;
    private Instant generatedAt;

    private int totalDockDoors;
    private int availableDockDoors;
    private int occupiedDockDoors;

    private int totalYardParkingSlots;
    private int availableYardParkingSlots;
    private int occupiedYardParkingSlots;

    private int scheduledAppointmentsCount;
    private int trailersInYardWaitingCount;
    private int trailersSpottedAtDockCount;
    private int detentionAlertCount;

    private List<YardLocation> yardLocations;
    private List<DockAppointment> activeAppointments;
}
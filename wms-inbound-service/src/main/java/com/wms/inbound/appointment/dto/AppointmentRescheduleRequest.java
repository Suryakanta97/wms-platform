package com.wms.inbound.appointment.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.Instant;

@Data
public class AppointmentRescheduleRequest {
    private String newDockDoorCode;

    @NotNull
    private Instant newSlotStart;

    @NotNull
    private Instant newSlotEnd;

    private String reason;
}
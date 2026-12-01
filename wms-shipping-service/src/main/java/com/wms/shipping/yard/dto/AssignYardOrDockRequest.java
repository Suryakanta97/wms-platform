package com.wms.shipping.yard.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AssignYardOrDockRequest {

    @NotBlank
    private String operatorId;

    @NotBlank
    private String targetYardLocationCode;     // Dock door (e.g., DOCK-OUT-01) or Yard slot (e.g., YARD-SLOT-02)

    private String assignedJockeyId;
    private String remarks;
}
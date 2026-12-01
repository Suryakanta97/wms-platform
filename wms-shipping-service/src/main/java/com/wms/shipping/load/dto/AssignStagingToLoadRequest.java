package com.wms.shipping.load.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class AssignStagingToLoadRequest {

    @NotEmpty
    private List<String> stagingNumbers;

    // Optional stop-sequence overrides per customerCode or orderNumber (e.g., {"CUST-A": 1, "CUST-B": 2})
    // Stop N is loaded into the truck first (LIFO) so Stop 1 comes off first at the initial delivery drop
    private Map<String, Integer> stopSequenceByCustomerOrOrder;

    // Optional volume override per handling unit LPN in cubic meters (CBM)
    private Map<String, Double> unitVolumeCbmOverrides;

    private String operatorId = "LOAD_PLANNER";
}
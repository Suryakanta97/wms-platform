package com.wms.putaway.directed.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AssignPutawayRequest {
    @NotBlank
    private String operatorId;
}
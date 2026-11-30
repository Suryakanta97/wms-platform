package com.wms.inbound.po.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class PoCancelRequest {
    @NotBlank
    private String cancelledBy;
    @NotBlank
    private String reason;
}
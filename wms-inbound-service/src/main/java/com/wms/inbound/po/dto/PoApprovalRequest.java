package com.wms.inbound.po.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class PoApprovalRequest {
    @NotBlank
    private String approverId;
    private String comments;
}
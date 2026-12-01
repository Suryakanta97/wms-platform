package com.wms.order.sales.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CancelSalesOrderRequest {

    @NotBlank
    private String cancelledBy;

    @NotBlank
    private String reason;
}
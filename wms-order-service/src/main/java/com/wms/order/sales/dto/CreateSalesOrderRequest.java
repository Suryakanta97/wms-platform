package com.wms.order.sales.dto;

import com.wms.order.sales.model.SalesOrderLine;
import com.wms.order.sales.model.ShippingAddress;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
public class CreateSalesOrderRequest {

    @NotBlank
    private String orderNumber;

    private String externalErpOrderId;

    // B2B_WHOLESALE | B2C_ECOMMERCE | TEXTILE_ROLL_DISPATCH | STO_TRANSFER
    private String orderType = "B2B_WHOLESALE";

    @NotBlank
    private String customerCode;

    private String customerName;
    private String ownerCustomerCode;

    // SAME_DAY | URGENT | HIGH | NORMAL
    private String priority = "NORMAL";

    private Instant requestedDeliveryAt;
    private Instant slaCutoffAt;

    private String carrierCode;
    private String shippingServiceLevel = "STANDARD";
    private String routeCode;
    private String incoterms;

    @Valid
    @NotNull
    private ShippingAddress shippingAddress;

    private boolean allowPartialShipment = true;
    private boolean allowBackorder = true;
    private String allocationStrategyOverride;

    // When true, immediately moves order to READY_FOR_ALLOCATION and emits SALES_ORDER_RELEASED
    private boolean releaseImmediately = true;

    private String currency = "INR";

    @Valid
    @NotEmpty
    private List<SalesOrderLine> lines;

    private Map<String, Object> customAttributes;
}
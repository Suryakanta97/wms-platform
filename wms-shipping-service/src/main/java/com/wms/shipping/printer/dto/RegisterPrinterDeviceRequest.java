package com.wms.shipping.printer.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class RegisterPrinterDeviceRequest {

    @NotBlank
    private String printerCode;                // e.g., ZEBRA-PACK-01

    @NotBlank
    private String deviceName;

    private String deviceCategory = "THERMAL_LABEL_PRINTER";
    private String manufacturer = "ZEBRA";
    private String modelNumber = "ZT411";
    private String serialNumber;
    private String firmwareVersion;

    private String zoneCode;
    private String stationCode;
    private String ownerCustomerCode;

    // RAW_TCP_SOCKET | EDGE_AGENT_PULL | SIMULATED_VIRTUAL
    private String connectionProtocol = "SIMULATED_VIRTUAL";
    private String ipAddress;
    private Integer tcpPort = 9100;
    private Integer socketTimeoutMs = 3000;
    private String edgeAgentId;

    private String supportedLanguage = "ZPL";
    private Integer dpi = 203;
    private Double labelWidthInches = 4.0;
    private Double labelHeightInches = 6.0;
    private List<String> supportedLabelTypes;

    private String failoverPrinterCode;
    private Map<String, Object> customAttributes;
}
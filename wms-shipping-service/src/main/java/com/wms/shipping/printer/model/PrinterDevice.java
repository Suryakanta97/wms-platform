package com.wms.shipping.printer.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "printer_devices")
@CompoundIndex(name = "idx_tenant_wh_printer_code", def = "{'tenantId': 1, 'warehouseId': 1, 'printerCode': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_printer_status", def = "{'tenantId': 1, 'warehouseId': 1, 'operationalStatus': 1}")
public class PrinterDevice extends TenantAwareDocument {

    @NotBlank
    private String printerCode;                // e.g., ZEBRA-PACK-01, ZEBRA-DOCK-01, LASER-DISP-01

    @NotBlank
    private String deviceName;                 // e.g., Zebra ZT411 Pack Bench #1

    // THERMAL_LABEL_PRINTER | LASER_DOCUMENT_PRINTER | RFID_ENCODER_PRINTER
    @NotBlank
    private String deviceCategory = "THERMAL_LABEL_PRINTER";

    private String manufacturer;               // ZEBRA | HONEYWELL | SATO | HP
    private String modelNumber;                // ZT411 | PM45 | CL4NX
    private String serialNumber;
    private String firmwareVersion;

    // Physical Warehouse Placement
    private String zoneCode;
    private String stationCode;                // e.g., PACK-STN-01, DOCK-OUT-01, STAGE-RMA-01
    private String ownerCustomerCode;          // Optional dedicated printer for a specific 3PL client

    // Network & Protocol Configuration
    // RAW_TCP_SOCKET | EDGE_AGENT_PULL | SIMULATED_VIRTUAL
    @NotBlank
    private String connectionProtocol = "SIMULATED_VIRTUAL";

    private String ipAddress;                  // e.g., 192.168.10.51 (required for RAW_TCP_SOCKET)
    private Integer tcpPort = 9100;            // Standard JetDirect / Zebra raw ZPL TCP port
    private Integer socketTimeoutMs = 3000;
    private String edgeAgentId;                // Local print-bridge daemon ID for EDGE_AGENT_PULL

    // Media & Print Language Capabilities
    // ZPL | EPL | PDF | ESC_POS
    private String supportedLanguage = "ZPL";
    private Integer dpi = 203;                 // 203 | 300 | 600
    private Double labelWidthInches = 4.0;
    private Double labelHeightInches = 6.0;
    private List<String> supportedLabelTypes = new ArrayList<>(); // CARTON_LABEL, SHIPPING_LABEL, PALLET_LABEL

    // Automatic Failover Printer when this device is OFFLINE / PAPER_OUT / RIBBON_OUT
    private String failoverPrinterCode;

    // Live Telemetry & Counters
    // ONLINE | OFFLINE | PAPER_OUT | RIBBON_OUT | PAUSED | MAINTENANCE
    private String operationalStatus = "ONLINE";
    private String lastErrorMessage;
    private Instant lastHeartbeatAt;
    private Instant lastPrintedAt;
    private Long totalJobsPrinted = 0L;

    private boolean active = true;

    private Map<String, Object> customAttributes;
}
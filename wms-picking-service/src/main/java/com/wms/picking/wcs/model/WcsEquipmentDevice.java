package com.wms.picking.wcs.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "wcs_equipment_devices")
@CompoundIndex(name = "idx_tenant_wh_wcs_dev_code", def = "{'tenantId': 1, 'warehouseId': 1, 'deviceCode': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_wcs_cat_status", def = "{'tenantId': 1, 'warehouseId': 1, 'deviceCategory': 1, 'operationalStatus': 1}")
public class WcsEquipmentDevice extends TenantAwareDocument {

    @NotBlank
    private String deviceCode;                 // e.g., AMR-BOT-01, PTL-WALL-01, CONV-DIV-01

    @NotBlank
    private String deviceName;

    // AMR_ROBOT | AGV_TUGGER | PTL_WALL_CONTROLLER | CONVEYOR_DIVERTER | ASRS_SHUTTLE
    @NotBlank
    private String deviceCategory;

    private String vendorName;                 // e.g., GreyOrange, Geek+, Locus, Dematic
    private String modelNumber;
    private String firmwareVersion;

    // Physical Floor Placement & Coordinates
    private String zoneCode;                   // e.g., ZONE_G2P_01, ZONE_SORT_01
    private String stationCode;                // e.g., PICK-STN-01, SORT-WALL-01
    private String currentLocationNode;        // Current aisle/waypoint/charger node (e.g., NODE-A01-04)
    private Double coordinateX = 0.0;
    private Double coordinateY = 0.0;

    // AMR / AGV Telemetry & Battery Governance
    private Double maxPayloadKg = 500.0;
    private Integer batteryPct = 100;
    private Integer lowBatteryThresholdPct = 20;
    private String assignedChargerNode = "CHARGER-BAY-01";

    // Connectivity & Endpoint
    // REST_WEBHOOK | MQTT_BRIDGE | MODBUS_TCP | SIMULATED_WCS
    private String protocolType = "SIMULATED_WCS";
    private String endpointUri;

    // Operational State
    // IDLE | BUSY | CHARGING | FAULT | OFFLINE
    private String operationalStatus = "IDLE";
    private String activeMissionNumber;
    private String lastFaultCode;
    private String lastFaultMessage;

    private Instant lastHeartbeatAt;
    private Long totalMissionsCompleted = 0L;
    private boolean active = true;

    private Map<String, Object> customAttributes;
}
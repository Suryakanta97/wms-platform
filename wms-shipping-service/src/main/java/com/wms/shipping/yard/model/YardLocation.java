package com.wms.shipping.yard.model;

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
@Document(collection = "yard_locations")
@CompoundIndex(name = "idx_wh_yard_loc_code", def = "{'warehouseId': 1, 'yardLocationCode': 1}", unique = true)
@CompoundIndex(name = "idx_wh_yard_cat_status", def = "{'warehouseId': 1, 'locationCategory': 1, 'operationalStatus': 1}")
public class YardLocation extends TenantAwareDocument {

    @NotBlank
    private String yardLocationCode;           // e.g., DOCK-IN-01, DOCK-OUT-01, YARD-SLOT-01

    @NotBlank
    private String locationName;

    // DOCK_DOOR | YARD_PARKING_SLOT
    @NotBlank
    private String locationCategory;

    // INBOUND | OUTBOUND | DUAL (applicable for DOCK_DOOR)
    private String dockDirection = "DUAL";

    private boolean reeferPowerAvailable = false;
    private Double maxVehicleLengthFeet = 53.0;

    // Live Occupancy State
    // AVAILABLE | RESERVED | OCCUPIED | MAINTENANCE
    private String operationalStatus = "AVAILABLE";

    private String occupiedByTenantId;
    private String occupiedByAppointmentNumber;
    private String occupiedByVehicleNumber;
    private String occupiedByTrailerNumber;
    private String occupiedByLoadOrAsnNumber;
    private Instant occupiedSince;

    private String maintenanceReason;
    private Map<String, Object> customAttributes;
}
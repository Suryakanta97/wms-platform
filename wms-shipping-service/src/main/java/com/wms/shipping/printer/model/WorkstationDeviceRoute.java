package com.wms.shipping.printer.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "workstation_device_routes")
@CompoundIndex(
        name = "idx_tenant_wh_station_lbltype",
        def = "{'tenantId': 1, 'warehouseId': 1, 'stationCode': 1, 'labelType': 1}",
        unique = true
)
public class WorkstationDeviceRoute extends TenantAwareDocument {

    @NotBlank
    private String stationCode;                // e.g., PACK-STN-01, DOCK-OUT-01, STAGE-RMA-01

    // CARTON_LABEL | SHIPPING_LABEL | PALLET_LABEL | LPN_LABEL | BOL_DOCUMENT | ALL
    @NotBlank
    private String labelType;

    @NotBlank
    private String primaryPrinterCode;         // e.g., ZEBRA-PACK-01

    private String backupPrinterCode;          // e.g., ZEBRA-PACK-02
    private Integer defaultCopies = 1;
    private boolean active = true;

    private Map<String, Object> customAttributes;
}
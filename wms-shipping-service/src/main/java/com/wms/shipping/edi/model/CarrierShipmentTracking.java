package com.wms.shipping.edi.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "carrier_shipment_trackings")
@CompoundIndex(name = "idx_tenant_wh_trk_no", def = "{'tenantId': 1, 'warehouseId': 1, 'trackingNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_trk_shp", def = "{'tenantId': 1, 'warehouseId': 1, 'shipmentNumber': 1}")
public class CarrierShipmentTracking extends TenantAwareDocument {

    @NotBlank
    private String trackingNumber;             // Carrier AWB / Waybill / PRO number

    private String carrierCode;
    private String shipmentNumber;             // Linked Module 23 ShipmentDispatch
    private String loadNumber;                 // Linked Module 21 TruckLoad
    private String bolNumber;
    private String orderNumber;
    private String cartonLpn;
    private String sscc18Barcode;
    private String customerCode;
    private String customerName;

    // MANIFESTED | PICKED_UP | IN_TRANSIT | AT_DESTINATION_HUB | OUT_FOR_DELIVERY | DELIVERED | DELIVERY_EXCEPTION
    private String currentStatus;
    private String latestHubLocation;
    private Instant lastUpdatedAt;

    private Instant deliveredAt;
    private String podSignedBy;
    private String podDocumentUrl;

    private List<CarrierTrackingMilestone> milestones = new ArrayList<>();
}
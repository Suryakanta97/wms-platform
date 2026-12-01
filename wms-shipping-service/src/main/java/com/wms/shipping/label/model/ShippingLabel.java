package com.wms.shipping.label.model;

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
@Document(collection = "shipping_labels")
@CompoundIndex(name = "idx_tenant_wh_lbl_no", def = "{'tenantId': 1, 'warehouseId': 1, 'labelNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_lbl_lpn", def = "{'tenantId': 1, 'warehouseId': 1, 'targetLpn': 1, 'labelType': 1}")
@CompoundIndex(name = "idx_tenant_wh_lbl_order", def = "{'tenantId': 1, 'warehouseId': 1, 'orderNumber': 1}")
public class ShippingLabel extends TenantAwareDocument {

    @NotBlank
    private String labelNumber;                // e.g., LBL-2026-9A12F08C

    // CARTON_LABEL | PALLET_LABEL | SHIPPING_LABEL
    @NotBlank
    private String labelType;

    private String templateCode;
    private String formatLanguage;             // ZPL | EPL | PDF_JSON

    // Operational References (Modules 14, 18, 20, 21)
    private String orderNumber;
    private String waveNumber;
    private String packSessionNumber;
    private String customerCode;
    private String ownerCustomerCode;

    // Physical Handling Unit & Barcodes
    @NotBlank
    private String targetLpn;                  // Carton LPN (CTN-...) or Master Pallet LPN (PLT-...)

    private String sscc18Barcode;              // 18-digit GS1-128 Serial Shipping Container Code
    private String trackingNumber;             // Carrier AWB / Waybill number (for SHIPPING_LABEL)
    private String barcodeValue;               // Primary scannable barcode encoded on the label

    // For PALLET_LABEL: lists all child Carton LPNs consolidated onto this pallet
    private List<String> childCartonLpns = new ArrayList<>();

    // Routing & Physical Summary
    private String carrierCode;
    private String shippingServiceLevel;
    private String routeCode;
    private String stagingDockCode;
    private String sealNumber;
    private String boxSequenceDisplay;         // e.g., "1 of 2"
    private Double grossWeightKg;

    // Fully rendered ZPL II / printer command payload ready for thermal printer dispatch
    private String renderedPayload;

    // Printer & Audit Tracking
    private String targetPrinterId;            // e.g., ZEBRA-PACK-01 or ZEBRA-DOCK-02
    private Integer printCount = 0;
    private Instant firstPrintedAt;
    private Instant lastPrintedAt;
    private String lastPrintedByOperatorId;

    // GENERATED -> QUEUED_FOR_PRINT -> PRINTED -> VOIDED
    private String status;

    private String voidReason;

    private Map<String, Object> templateVariables;
}
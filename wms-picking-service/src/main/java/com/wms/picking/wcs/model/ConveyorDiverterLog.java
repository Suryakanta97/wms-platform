package com.wms.picking.wcs.model;

import com.wms.common.model.TenantAwareDocument;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "wcs_conveyor_diverter_logs")
@CompoundIndex(name = "idx_tenant_wh_conv_no", def = "{'tenantId': 1, 'warehouseId': 1, 'divertEventNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_conv_barcode", def = "{'tenantId': 1, 'warehouseId': 1, 'scannedBarcode': 1}")
public class ConveyorDiverterLog extends TenantAwareDocument {

    private String divertEventNumber;          // e.g., CNV-2026-8F12A09B
    private String diverterDeviceCode;         // e.g., CONV-DIV-01
    private String scannerStationNode;         // e.g., SCN-LOOP-MAIN-01

    private String scannedBarcode;             // Tote LPN, Carton LPN, or SSCC-18 barcode
    private Double measuredWeightKg;

    // Determined Routing Decision
    // PACK_BENCH_LANE | PUT_WALL_SORT_LANE | QC_EXCEPTION_LANE | SHIPPING_OUTBOUND_LANE | RECIRCULATE_LOOP
    private String routingAction;
    private String targetChuteOrLaneCode;
    private String routingRationale;

    private Instant scannedAt;
}
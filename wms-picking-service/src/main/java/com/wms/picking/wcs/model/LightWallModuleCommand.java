package com.wms.picking.wcs.model;

import com.wms.common.model.TenantAwareDocument;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "wcs_light_wall_commands")
@CompoundIndex(name = "idx_tenant_wh_ptl_no", def = "{'tenantId': 1, 'warehouseId': 1, 'commandNumber': 1}", unique = true)
@CompoundIndex(name = "idx_tenant_wh_ptl_wall_status", def = "{'tenantId': 1, 'warehouseId': 1, 'wallControllerCode': 1, 'status': 1}")
public class LightWallModuleCommand extends TenantAwareDocument {

    @NotBlank
    private String commandNumber;              // e.g., PTL-2026-8F12A09B

    // PICK_TO_LIGHT | PUT_TO_LIGHT | REPLENISH_TO_LIGHT | EXCEPTION_ALERT
    @NotBlank
    private String lightMode;

    @NotBlank
    private String wallControllerCode;         // e.g., PTL-WALL-01

    @NotBlank
    private String baySlotAddress;             // Hardware LED address (e.g., BAY-01-SLOT-04)

    // Linked Operational Context
    private String referenceDocumentNumber;    // PickTask, SortSession, or OrderNumber
    private String orderNumber;
    private String skuCode;
    private String itemBarcode;

    // LED Display State
    // GREEN | BLUE | AMBER | RED | WHITE
    private String ledColor = "GREEN";

    // SOLID | BLINK_SLOW | BLINK_FAST
    private String blinkPattern = "SOLID";

    private Integer displayQuantity;           // Number rendered on the 4-digit bay LED screen
    private Integer confirmedQuantity = 0;

    private String triggeredByOperatorId;
    private String confirmedByOperatorId;
    private Instant illuminatedAt;
    private Instant confirmedAt;

    // ILLUMINATED -> BUTTON_CONFIRMED | SHORT_QUANTITY_PRESSED | TIMED_OUT | CANCELLED
    private String status;
}